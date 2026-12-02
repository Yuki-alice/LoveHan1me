package lovehan1me.core.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class AccountSession(
    val isLoggedIn: Boolean = false,
    val cookie: String = "",
    val userId: String = "",
)
