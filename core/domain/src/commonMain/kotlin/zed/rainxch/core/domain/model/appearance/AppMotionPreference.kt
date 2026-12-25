package zed.rainxch.core.domain.model.appearance

import kotlinx.serialization.Serializable

@Serializable
enum class AppMotionPreference {
    SYSTEM,
    FULL,
    SUBTLE,
    OFF,
    ;

    companion object {
        fun fromName(name: String?): AppMotionPreference = entries.find { it.name == name } ?: SYSTEM
    }
}
