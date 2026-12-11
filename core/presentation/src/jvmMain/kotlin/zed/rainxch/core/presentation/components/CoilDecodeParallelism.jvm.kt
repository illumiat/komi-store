package zed.rainxch.core.presentation.components

private const val DESKTOP_MIN_COIL_DECODE_PARALLELISM = 3
private const val DESKTOP_MAX_COIL_DECODE_PARALLELISM = 6

internal actual fun defaultCoilDecodeParallelism(): Int =
    Runtime
        .getRuntime()
        .availableProcessors()
        .coerceIn(DESKTOP_MIN_COIL_DECODE_PARALLELISM, DESKTOP_MAX_COIL_DECODE_PARALLELISM)
