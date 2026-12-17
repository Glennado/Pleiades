package com.dormsign.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class AppStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "dormsign_state.json")
    private val mutex = Mutex()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<AppStateData> = _state.asStateFlow()

    val current: AppStateData
        get() = _state.value

    private fun loadInitial(): AppStateData {
        if (!file.exists()) return AppStateData()
        return runCatching {
            json.decodeFromString<AppStateData>(file.readText(Charsets.UTF_8))
        }.getOrElse {
            AppStateData()
        }
    }

    suspend fun update(transform: (AppStateData) -> AppStateData): AppStateData {
        return mutex.withLock {
            val updated = transform(_state.value)
            _state.value = updated
            withContext(Dispatchers.IO) {
                val tmp = File(file.parentFile, "${file.name}.tmp")
                tmp.writeText(json.encodeToString(updated), Charsets.UTF_8)
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
            updated
        }
    }

    suspend fun upsertAccount(account: DormAccount) {
        update { data ->
            val exists = data.accounts.any { it.phone == account.phone }
            val nextAccounts = if (exists) {
                data.accounts.map { if (it.phone == account.phone) account else it }
            } else {
                val shouldBePrimary = data.accounts.isEmpty() || account.isPrimary
                val normalized = if (shouldBePrimary) {
                    data.accounts.map { it.copy(isPrimary = false) } + account.copy(isPrimary = true)
                } else {
                    data.accounts + account
                }
                normalized
            }
            data.copy(accounts = nextAccounts)
        }
    }

    suspend fun removeAccount(phone: String) {
        update { data ->
            val remaining = data.accounts.filterNot { it.phone == phone }
            val fixed = if (remaining.isNotEmpty() && remaining.none { it.isPrimary }) {
                remaining.mapIndexed { idx, acc -> acc.copy(isPrimary = idx == 0) }
            } else {
                remaining
            }
            data.copy(accounts = fixed)
        }
    }

    suspend fun setPrimaryAccount(phone: String) {
        update { data ->
            data.copy(accounts = data.accounts.map { it.copy(isPrimary = it.phone == phone) })
        }
    }

    suspend fun appendLog(entry: SignLogEntry) {
        update { data ->
            val merged = (listOf(entry) + data.signLogs).take(100)
            data.copy(signLogs = merged)
        }
    }
}
