package zed.rainxch.core.data.repository

import kotlin.random.Random

internal fun newDiagnosticOperationId(): String = Random.nextLong().toHexString()
