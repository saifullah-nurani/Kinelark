package io.github.saifullah.nurani.kinelark.sample

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable

@Composable
internal actual fun OnBack(action: () -> Unit) = BackHandler(onBack = action)
