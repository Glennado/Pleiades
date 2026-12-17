package com.dormsign.app.core.campus

import com.dormsign.app.core.network.AppJson
import com.dormsign.app.core.network.arr
import com.dormsign.app.core.network.asObjOrNull
import com.dormsign.app.core.network.intVal
import com.dormsign.app.core.network.obj
import com.dormsign.app.core.network.parseJsonObject
import com.dormsign.app.core.network.str
import com.dormsign.app.data.CampusSchoolConfig
import com.dormsign.app.data.DeadlineItem
import com.dormsign.app.data.DeadlineType
import com.dormsign.app.data.LibraryBookDetail
import com.dormsign.app.data.LibraryBookSummary
import com.dormsign.app.data.LibraryCollectionItem
import com.dormsign.app.data.LibraryLoanItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.LocalDate
import java.time.ZoneId

data class LibrarySearchPage(
    val total: Int,
    val books: List<LibraryBookSummary>
)

data class LibraryLoanPage(
    val total: Int,
    val remainingQuota: Int?,
    val items: List<LibraryLoanItem>
)

class LibspApi(
    private val config: CampusSchoolConfig,
    private val baseClient: OkHttpClient,
    private val noRedirectClient: OkHttpClient,
    private val cookieJar: CampusCookieJar,
    private val requestCasTicket: suspend (String) -> String,
    private val readSavedJwt: () -> String,
    private val saveJwt: suspend (String) -> Unit
) {
    private val routeMutex = Mutex()
    private val loginMutex = Mutex()

    @Volatile
    private var routeInitialized = false

    private val libspHost = config.libspUrl.toHttpUrl().host

    companion object {
        private const val LIBSP_CAS_SERVICE = "https://tyrzfw.chaoxing.com/auth3/tjustb/cas/index"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun loanToDeadlineItem(loan: LibraryLoanItem, accountPhone: String): DeadlineItem? {
            val dueStr = loan.dueDate.trim()
            if (dueStr.isBlank()) return null
            val dueMs = parseDueDateMillis(dueStr)
            return DeadlineItem(
                id = "lib_loan_${loan.loanId.ifBlank { loan.barcode.ifBlank { loan.title.hashCode().toString() } }}",
                type = DeadlineType.BOOK_DUE,
                title = "归还《${loan.title}》",
                courseName = buildList {
                    add("图书馆借阅")
                    if (loan.callNo.isNotBlank()) add(loan.callNo)
                }.joinToString(" · "),
                deadlineMillis = dueMs,
                deadlineText = dueStr,
                statusText = if (loan.renewCount > 0) "已续借${loan.renewCount}次" else "在借中",
                isCompleted = false,
                accountPhone = accountPhone
            )
        }

        private fun parseDueDateMillis(dateText: String): Long? {
            val match = Regex("""(\d{4})-(\d{1,2})-(\d{1,2})""").find(dateText) ?: return null
            val y = match.groupValues[1].toIntOrNull() ?: return null
            val m = match.groupValues[2].toIntOrNull() ?: return null
            val d = match.groupValues[3].toIntOrNull() ?: return null
            return runCatching {
                LocalDate.of(y, m, d)
                    .atTime(21, 0)
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull()
        }
    }

    private suspend fun ensureRouteCookie() {
        if (routeInitialized && cookieJar.hasCookie(libspHost, "route")) return
        routeMutex.withLock {
            if (routeInitialized && cookieJar.hasCookie(libspHost, "route")) return
            val req = baseRequestBuilder("/find/findConfig/getMenuList", withAuth = false).get().build()
            runCatching { baseClient.newCall(req).execute().close() }
            routeInitialized = true
        }
    }

    private fun baseRequestBuilder(path: String, withAuth: Boolean): Request.Builder {
        val url = if (path.startsWith("http")) path else "${config.libspUrl}$path"
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("groupCode", config.libspGroupCode)
            .header("x-lang", "CHI")
            .header("content-language", "zh_CN")
            .header("Origin", config.libspUrl)
            .header("Referer", "${config.libspUrl}/")
        if (withAuth) {
            val jwt = readSavedJwt()
            if (jwt.isNotBlank()) {
                builder.header("jwtOpacAuth", jwt)
            }
        }
        return builder
    }

    private suspend fun requestJson(
        method: String,
        path: String,
        body: JsonObject? = null,
        withAuth: Boolean = false
    ): JsonObject = withContext(Dispatchers.IO) {
        ensureRouteCookie()
        if (withAuth && readSavedJwt().isBlank()) {
            loginWithCas()
        }
        val first = executeJsonCall(method, path, body, withAuth)
        if (!withAuth || !isAuthFailure(first)) return@withContext first

        // JWT 失效：静默通过 CAS 重新换取 LibSP JWT 并重试一次
        loginWithCas(force = true)
        val retry = executeJsonCall(method, path, body, withAuth = true)
        if (isAuthFailure(retry)) {
            throw CampusException("图书馆登录已失效，请重新绑定统一认证")
        }
        retry
    }

    private fun executeJsonCall(
        method: String,
        path: String,
        body: JsonObject?,
        withAuth: Boolean
    ): JsonObject {
        val builder = baseRequestBuilder(path, withAuth)
        if (method.equals("POST", ignoreCase = true)) {
            val payload = (body?.toString() ?: "{}").toRequestBody(JSON_MEDIA_TYPE)
            builder.post(payload)
        } else {
            builder.get()
        }
        return baseClient.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 401 || resp.code == 403) {
                return@use buildJsonObject { put("errCode", JsonPrimitive("401")) }
            }
            if (!resp.isSuccessful) {
                throw CampusException("图书馆系统请求失败 (HTTP ${resp.code})")
            }
            parseJsonObject(raw)
        }
    }

    private fun isAuthFailure(json: JsonObject): Boolean {
        val errCode = json.str("errCode").orEmpty()
        val msg = json.str("message").orEmpty() + json.str("errMsg").orEmpty()
        return errCode == "401" ||
            errCode == "403" ||
            msg.contains("登录") ||
            msg.contains("token", ignoreCase = true) ||
            msg.contains("jwt", ignoreCase = true)
    }

    private suspend fun loginWithCas(force: Boolean = false) = withContext(Dispatchers.IO) {
        loginMutex.withLock {
            if (!force && readSavedJwt().isNotBlank()) return@withLock
            ensureRouteCookie()
            val ticket = requestCasTicket(LIBSP_CAS_SERVICE)

            // 1. 携带 CAS ticket 访问超星统一认证网关
            val step1Url = "$LIBSP_CAS_SERVICE?ticket=$ticket"
            val step1Loc = noRedirectClient.newCall(
                Request.Builder()
                    .url(step1Url)
                    .header("User-Agent", DESKTOP_UA)
                    .get()
                    .build()
            ).execute().use { resp ->
                if (resp.code !in 300..399) {
                    throw CampusException("图书馆统一认证跳转失败 (HTTP ${resp.code})")
                }
                resp.header("Location").orEmpty()
            }
            if (step1Loc.isBlank()) throw CampusException("图书馆认证缺少跳转地址")

            // 2. 获取 casreceive 授权页 HTML
            cookieJar.setCookie(
                host = "tyrzfw.chaoxing.com",
                name = "firstReferer",
                value = "${config.libspUrl}/find/sso/login/tjustb/0?opacRoute=/Home"
            )
            val step2Html = noRedirectClient.newCall(
                Request.Builder()
                    .url(step1Loc)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Referer", "${config.authServerUrl}/")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful) throw CampusException("图书馆认证授权页响应异常 (HTTP ${resp.code})")
                resp.body?.string().orEmpty()
            }

            val casReceiveRaw = Regex("""casreceive([^"']+)["']""").find(step2Html)?.groupValues?.getOrNull(1)
                ?: throw CampusException("未能提取超星图书馆 casreceive 参数")
            val casReceiveParam = unescapeUnicode(casReceiveRaw)
            val step3Url = "https://passport2-api.chaoxing.com/api/v2/casreceive$casReceiveParam"

            // 3. 换取超星认证态
            cookieJar.setCookie(
                host = "passport2-api.chaoxing.com",
                name = "firstReferer",
                value = "${config.libspUrl}/find/sso/login/tjustb/0?opacRoute=/Home"
            )
            noRedirectClient.newCall(
                Request.Builder()
                    .url(step3Url)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Referer", "${config.authServerUrl}/")
                    .get()
                    .build()
            ).execute().use { resp ->
                if (!resp.isSuccessful && resp.code !in 300..399) {
                    throw CampusException("图书馆超星认证回调失败 (HTTP ${resp.code})")
                }
            }

            // 4. 访问 refer URL 落地图书馆并动态跟踪重定向提取 jwt
            val referEncoded = Regex("""[?&]refer=([^&]+)""").find(step3Url)?.groupValues?.getOrNull(1)
                ?: throw CampusException("图书馆认证缺少 refer 回调参数")
            var nextRefUrl: String? = URLDecoder.decode(referEncoded, "UTF-8")
            var jwt = ""
            var refHops = 0
            var curReferer = "https://passport2-api.chaoxing.com/"

            while (!nextRefUrl.isNullOrBlank() && refHops < 5 && jwt.isBlank()) {
                refHops++
                val target = nextRefUrl!!
                nextRefUrl = null
                val foundInTarget = Regex("""[?&]jwt=([^&\s]+)""").find(target)?.groupValues?.getOrNull(1)
                if (!foundInTarget.isNullOrBlank()) {
                    jwt = foundInTarget
                    break
                }
                val loc = noRedirectClient.newCall(
                    Request.Builder()
                        .url(target)
                        .header("User-Agent", DESKTOP_UA)
                        .header("Referer", curReferer)
                        .get()
                        .build()
                ).execute().use { resp ->
                    resp.header("Location").orEmpty()
                }
                if (loc.isNotBlank()) {
                    Regex("""[?&]jwt=([^&\s]+)""").find(loc)?.groupValues?.getOrNull(1)?.let {
                        jwt = it
                    }
                    if (jwt.isBlank()) {
                        nextRefUrl = if (loc.startsWith("http")) loc else "${config.libspUrl}$loc"
                        curReferer = target
                    }
                }
            }

            if (jwt.isBlank()) {
                throw CampusException("未能获取图书馆 JWT 凭证，请稍后重试")
            }

            cookieJar.setCookie(libspHost, "jwt", jwt)
            saveJwt(jwt)
        }
    }

    suspend fun popularKeywords(): List<String> {
        val json = requestJson("GET", "/find/popularSearch/get?searchValue=0", withAuth = false)
        val arr = json.arr("data") ?: return emptyList()
        return arr.mapNotNull { elem ->
            when (elem) {
                is JsonPrimitive -> elem.content.takeIf { it.isNotBlank() }
                is JsonObject -> elem.str("searchWord") ?: elem.str("word") ?: elem.str("name")
                else -> null
            }
        }.distinct().take(12)
    }

    suspend fun hotBorrows(page: Int = 1, rows: Int = 10): List<LibraryBookSummary> {
        val body = buildJsonObject {
            put("libCode", JsonPrimitive(""))
            put("disCode", JsonNull)
            put("statRange", JsonPrimitive(30))
            put("page", JsonPrimitive(page))
            put("rows", JsonPrimitive(rows))
            put("sortType", JsonPrimitive(1))
            put("indexFlag", JsonPrimitive(1))
        }
        val json = requestJson("POST", "/find/index/getHotLoan", body, withAuth = false)
        val list = json.obj("data")?.arr("result") ?: return emptyList()
        return list.mapNotNull { elem ->
            val o = elem.asObjOrNull() ?: return@mapNotNull null
            val id = o.str("recordId") ?: return@mapNotNull null
            val title = o.str("title").orEmpty().ifBlank { return@mapNotNull null }
            val loanCount = o.str("loanCount").orEmpty()
            LibraryBookSummary(
                recordId = id,
                title = title,
                author = o.str("author").orEmpty(),
                publisher = o.str("publish") ?: o.str("publisher").orEmpty(),
                publishYear = o.str("pubDate") ?: o.str("publishYear").orEmpty(),
                isbn = o.str("isbn").orEmpty(),
                callNo = o.str("callNo") ?: o.str("callNoOne").orEmpty(),
                extraBadge = if (loanCount.isNotBlank()) "借阅 $loanCount 次" else "热门"
            )
        }
    }

    suspend fun newBooks(page: Int = 1, rows: Int = 10): List<LibraryBookSummary> {
        val body = buildJsonObject {
            put("page", JsonPrimitive(page))
            put("rows", JsonPrimitive(rows))
            put("disCode", JsonPrimitive(""))
            put("callNo", JsonPrimitive(""))
            put("sortField", JsonPrimitive("in_date"))
            put("sortClause", JsonPrimitive("desc"))
            put("time", JsonPrimitive("2"))
            put("docCode", JsonPrimitive("1"))
            put("campusId", JsonArray(emptyList()))
            put("libCode", JsonPrimitive(""))
            put("locationId", JsonPrimitive(""))
            put("opacSearchLangCode", JsonPrimitive(""))
            put("searchWord", JsonPrimitive(""))
        }
        val json = requestJson("POST", "/find/index/getNewBook", body, withAuth = false)
        val list = json.obj("data")?.arr("searchResult") ?: return emptyList()
        return list.mapNotNull { parseSearchBookObj(it.asObjOrNull(), badge = "新书") }
    }

    suspend fun search(
        keyword: String,
        searchField: String = "keyWord",
        page: Int = 1,
        rows: Int = 15,
        onlyOnShelf: Boolean = false
    ): LibrarySearchPage {
        val emptyArr = JsonArray(emptyList())
        val body = buildJsonObject {
            put("searchFieldContent", JsonPrimitive(keyword.trim()))
            put("searchField", JsonPrimitive(searchField))
            put("page", JsonPrimitive(page))
            put("rows", JsonPrimitive(rows))
            put("docCode", emptyArr)
            put("litCode", emptyArr)
            put("matchMode", JsonPrimitive("2"))
            put("resourceType", emptyArr)
            put("subject", emptyArr)
            put("discode1", emptyArr)
            put("publisher", emptyArr)
            put("libCode", emptyArr)
            put("locationId", emptyArr)
            put("eCollectionIds", emptyArr)
            put("neweCollectionIds", emptyArr)
            put("curLocationId", emptyArr)
            put("campusId", emptyArr)
            put("kindNo", emptyArr)
            put("collectionName", emptyArr)
            put("author", emptyArr)
            put("langCode", emptyArr)
            put("countryCode", emptyArr)
            put("publishBegin", JsonNull)
            put("publishEnd", JsonNull)
            put("coreInclude", emptyArr)
            put("ddType", emptyArr)
            put("verifyStatus", emptyArr)
            put("group", emptyArr)
            put("sortField", JsonPrimitive("relevance"))
            put("sortClause", JsonPrimitive("asc"))
            put("onlyOnShelf", if (onlyOnShelf) JsonPrimitive("1") else JsonNull)
            put("searchItems", JsonNull)
            put("newCoreInclude", emptyArr)
            put("customSub", emptyArr)
            put("customSub0", emptyArr)
            put("indexSearch", JsonPrimitive(1))
        }
        val json = requestJson("POST", "/find/unify/search", body, withAuth = false)
        val data = json.obj("data") ?: return LibrarySearchPage(0, emptyList())
        val total = data.intVal("numFound") ?: 0
        val books = data.arr("searchResult").orEmpty().mapNotNull { parseSearchBookObj(it.asObjOrNull()) }
        return LibrarySearchPage(total = total, books = books)
    }

    suspend fun bookDetailWithCollections(recordId: String): LibraryBookDetail {
        val encodedId = URLEncoder.encode(recordId, "UTF-8")
        val detailJson = requestJson("GET", "/find/searchResultDetail/getDetail?recordId=$encodedId", withAuth = false)
        val dData = detailJson.obj("data")
        val title = dData?.str("clearTitle")
            ?: dData?.obj("baseMarcInfoDto")?.str("title")
            ?: "图书详情"

        val fields = dData?.arr("bean2List").orEmpty().mapNotNull { elem ->
            val o = elem.asObjOrNull() ?: return@mapNotNull null
            val k = o.str("description").orEmpty().trim()
            val v = o.str("fieldVal").orEmpty()
                .replace(Regex("<[^>]+>"), "")
                .replace("\r", "")
                .trim()
            if (k.isBlank() || v.isBlank()) null else (k to v)
        }

        val colBody = buildJsonObject {
            put("recordId", JsonPrimitive(recordId))
            put("page", JsonPrimitive(1))
            put("rows", JsonPrimitive(30))
            put("callNo", JsonPrimitive(""))
            put("sortType", JsonPrimitive(0))
            put("isUnify", JsonPrimitive(true))
            put("entrance", JsonNull)
        }
        val colJson = runCatching {
            requestJson("POST", "/find/physical/groupitems", colBody, withAuth = false)
        }.getOrNull()
        val cData = colJson?.obj("data")
        val totalCol = cData?.intVal("totalCount") ?: 0
        val collections = cData?.arr("list").orEmpty().mapNotNull { elem ->
            val o = elem.asObjOrNull() ?: return@mapNotNull null
            val circLabel = when (o.str("circAttr")) {
                "0" -> "可借"
                "1" -> "阅览"
                "2" -> "停借"
                "3" -> "保留本"
                "4" -> "业务用书"
                "5" -> "非可借"
                "6" -> "分馆藏书"
                else -> ""
            }
            LibraryCollectionItem(
                processType = o.str("processType").orEmpty(),
                circAttrLabel = circLabel,
                locationName = o.str("locationName").orEmpty(),
                callNo = o.str("callNo").orEmpty(),
                barcode = o.str("barcode").orEmpty(),
                inDate = o.str("inDate").orEmpty(),
                dueDate = o.str("dueDate") ?: o.str("normReturnDate").orEmpty()
            )
        }

        return LibraryBookDetail(
            recordId = recordId,
            title = title,
            fields = fields,
            collections = collections,
            totalCollections = if (totalCol > 0) totalCol else collections.size
        )
    }

    suspend fun currentLoans(page: Int = 1, rows: Int = 30): LibraryLoanPage {
        val body = buildJsonObject {
            put("searchType", JsonPrimitive(1))
            put("searchContent", JsonPrimitive(""))
            put("page", JsonPrimitive(page))
            put("rows", JsonPrimitive(rows))
            put("sortType", JsonPrimitive(2))
            put("startDate", JsonNull)
            put("endDate", JsonNull)
        }
        val json = requestJson("POST", "/find/loanInfo/loanList", body, withAuth = true)
        val data = json.obj("data") ?: return LibraryLoanPage(0, null, emptyList())
        val total = data.intVal("numFound") ?: 0
        val quota = data.intVal("loanNum")
        val items = data.arr("searchResult").orEmpty().mapNotNull { parseLoanObj(it.asObjOrNull()) }
        return LibraryLoanPage(total = total, remainingQuota = quota, items = items)
    }

    suspend fun loanHistory(page: Int = 1, rows: Int = 30): LibraryLoanPage {
        val body = buildJsonObject {
            put("searchType", JsonPrimitive(1))
            put("searchContent", JsonPrimitive(""))
            put("page", JsonPrimitive(page))
            put("rows", JsonPrimitive(rows))
            put("sortType", JsonPrimitive(0))
            put("startDate", JsonNull)
            put("endDate", JsonNull)
        }
        val json = requestJson("POST", "/find/loanInfo/loanHistoryList", body, withAuth = true)
        val data = json.obj("data") ?: return LibraryLoanPage(0, null, emptyList())
        val total = data.intVal("numFound") ?: 0
        val items = data.arr("searchResult").orEmpty().mapNotNull { parseLoanObj(it.asObjOrNull()) }
        return LibraryLoanPage(total = total, remainingQuota = null, items = items)
    }

    suspend fun renewBooks(loanIds: List<String>): String {
        if (loanIds.isEmpty()) throw CampusException("没有可续借的借阅记录")
        val body = buildJsonObject {
            put("loanIds", buildJsonArray { loanIds.forEach { add(JsonPrimitive(it)) } })
        }
        val json = requestJson("POST", "/find/lendbook/reNew", body, withAuth = true)
        val msg = json.str("message") ?: json.str("errMsg") ?: json.obj("data")?.str("message")
        return msg?.takeIf { it.isNotBlank() } ?: "续借请求已提交，请刷新查看最新应还日期"
    }

    private fun parseSearchBookObj(o: JsonObject?, badge: String = ""): LibraryBookSummary? {
        if (o == null) return null
        val id = o.str("recordId") ?: return null
        val title = o.str("title").orEmpty().ifBlank { return null }
        val onShelf = o.intVal("onShelfCount")
        val totalItem = o.intVal("pItemCount")
        val computedBadge = when {
            badge.isNotBlank() -> badge
            onShelf != null && totalItem != null -> "在馆 $onShelf/$totalItem"
            else -> o.str("docName").orEmpty()
        }
        return LibraryBookSummary(
            recordId = id,
            title = title,
            author = o.str("author").orEmpty(),
            publisher = o.str("publisher") ?: o.str("publish").orEmpty(),
            publishYear = o.str("publishYear") ?: o.str("pubDate").orEmpty(),
            isbn = o.str("isbn").orEmpty(),
            callNo = o.str("callNoOne") ?: o.str("callNo").orEmpty(),
            extraBadge = computedBadge
        )
    }

    private fun parseLoanObj(o: JsonObject?): LibraryLoanItem? {
        if (o == null) return null
        val title = o.str("title").orEmpty().ifBlank { return null }
        return LibraryLoanItem(
            loanId = o.str("loanId") ?: o.str("id").orEmpty(),
            recordId = o.str("recordId").orEmpty(),
            title = title,
            author = o.str("author").orEmpty(),
            loanDate = o.str("loanDate").orEmpty(),
            dueDate = o.str("normReturnDate") ?: o.str("dueDate").orEmpty(),
            returnDate = o.str("returnDate") ?: o.str("realReturnDate").orEmpty(),
            locationName = o.str("locationName").orEmpty(),
            callNo = o.str("callNo").orEmpty(),
            barcode = o.str("barcode").orEmpty(),
            renewCount = o.intVal("renewCount") ?: 0
        )
    }

    private fun unescapeUnicode(raw: String): String {
        return runCatching {
            val elem = AppJson.parseToJsonElement("\"$raw\"")
            (elem as? JsonPrimitive)?.content ?: raw
        }.getOrDefault(raw)
    }
}
