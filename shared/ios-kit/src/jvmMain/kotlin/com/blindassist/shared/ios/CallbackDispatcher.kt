package com.blindassist.shared.ios

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

internal actual fun callbackDispatcher(): CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)
