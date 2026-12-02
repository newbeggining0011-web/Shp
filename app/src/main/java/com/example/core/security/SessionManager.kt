package com.example.core.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class UserRole { OWNER, EMPLOYEE }

data class EmployeePermissions(
    val canCreateSales: Boolean = true,
    val canAddCustomers: Boolean = true,
    val canRecordPayments: Boolean = true,
    val canViewStock: Boolean = true,
    val canViewCustomerBalances: Boolean = true
)

data class ActiveSession(
    val userId: String,
    val userName: String,
    val role: UserRole,
    val permissions: EmployeePermissions = EmployeePermissions(),
    val unlockedAtUtc: Long = System.currentTimeMillis()
)

class SessionManager {
    private val _session = MutableStateFlow<ActiveSession?>(null)
    val session: StateFlow<ActiveSession?> = _session.asStateFlow()

    private val _lastInteractionUtc = MutableStateFlow(System.currentTimeMillis())

    fun unlock(session: ActiveSession) {
        _lastInteractionUtc.value = System.currentTimeMillis()
        _session.value = session
    }

    fun lock() {
        _session.value = null
    }

    fun recordInteraction() {
        _lastInteractionUtc.value = System.currentTimeMillis()
    }

    fun checkAutoLock(timeoutSeconds: Int) {
        val current = _session.value ?: return
        val elapsedMs = System.currentTimeMillis() - _lastInteractionUtc.value
        if (elapsedMs > timeoutSeconds * 1000L && current.unlockedAtUtc <= _lastInteractionUtc.value) {
            _session.value = null
        }
    }

    fun requireOwner(): ActiveSession {
        val s = _session.value ?: throw SecurityException("Session is locked")
        if (s.role != UserRole.OWNER) {
            throw SecurityException("Owner authorization required")
        }
        return s
    }

    fun requireUnlocked(): ActiveSession {
        return _session.value ?: throw SecurityException("Session is locked")
    }
}
