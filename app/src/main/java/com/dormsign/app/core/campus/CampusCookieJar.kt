package com.dormsign.app.core.campus

import com.dormsign.app.data.StoredCookie
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import java.util.concurrent.ConcurrentHashMap

class CampusCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, Cookie>()

    private fun keyOf(domain: String, path: String, name: String): String =
        "${domain.lowercase()}|$path|$name"

    fun restore(cookies: List<StoredCookie>) {
        cookies.forEach { saved ->
            if (saved.host.isBlank() || saved.name.isBlank()) return@forEach
            val hostParts = saved.host.split("|", limit = 2)
            val domain = hostParts[0]
            val path = hostParts.getOrNull(1)?.ifBlank { "/" } ?: "/"
            val cookie = Cookie.Builder()
                .name(saved.name)
                .value(saved.value)
                .domain(domain)
                .path(path)
                .build()
            store[keyOf(domain, path, saved.name)] = cookie
        }
    }

    fun setCookie(host: String, name: String, value: String, path: String = "/") {
        val cookie = Cookie.Builder()
            .name(name)
            .value(value)
            .domain(host)
            .path(path)
            .build()
        store[keyOf(host, path, name)] = cookie
    }

    fun hasCookie(host: String, name: String): Boolean {
        val now = System.currentTimeMillis()
        val lowerHost = host.lowercase()
        return store.values.any { cookie ->
            cookie.name == name &&
                cookie.value.isNotEmpty() &&
                cookie.expiresAt > now &&
                (cookie.domain.equals(lowerHost, ignoreCase = true) ||
                    lowerHost.endsWith(".${cookie.domain.lowercase()}"))
        }
    }

    fun clearHost(host: String) {
        val lower = host.lowercase()
        store.entries.removeIf { (_, c) ->
            c.domain.equals(lower, ignoreCase = true) || lower.endsWith(".${c.domain.lowercase()}")
        }
    }

    fun clearAll() {
        store.clear()
    }

    fun exportForHost(host: String): List<StoredCookie> {
        val now = System.currentTimeMillis()
        val lower = host.lowercase()
        return store.values
            .filter { c ->
                c.value.isNotEmpty() &&
                    c.expiresAt > now &&
                    (c.domain.equals(lower, ignoreCase = true) || lower.endsWith(".${c.domain.lowercase()}"))
            }
            .map { c ->
                StoredCookie(
                    host = "${c.domain}|${c.path}",
                    name = c.name,
                    value = c.value
                )
            }
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val now = System.currentTimeMillis()
        cookies.forEach { cookie ->
            val key = keyOf(cookie.domain, cookie.path, cookie.name)
            if (cookie.expiresAt <= now || cookie.value.isEmpty()) {
                store.remove(key)
            } else {
                store[key] = cookie
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val expiredKeys = mutableListOf<String>()
        val matched = linkedMapOf<String, Cookie>()
        store.forEach { (k, cookie) ->
            if (cookie.expiresAt <= now) {
                expiredKeys += k
            } else if (cookie.matches(url)) {
                val prev = matched[cookie.name]
                if (prev == null || cookie.path.length >= prev.path.length) {
                    matched[cookie.name] = cookie
                }
            }
        }
        expiredKeys.forEach { store.remove(it) }
        return matched.values.toList()
    }
}
