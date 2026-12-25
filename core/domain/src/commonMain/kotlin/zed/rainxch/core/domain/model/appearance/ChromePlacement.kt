package zed.rainxch.core.domain.model.appearance

enum class ChromePlacement {
    BOTTOM,
    TOP,
    ;

    companion object {
        val Default: ChromePlacement = BOTTOM

        fun fromName(name: String?): ChromePlacement = entries.firstOrNull { it.name == name } ?: Default
    }
}
