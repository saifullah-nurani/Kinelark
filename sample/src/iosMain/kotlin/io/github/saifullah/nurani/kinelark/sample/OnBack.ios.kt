package io.github.saifullah.nurani.kinelark.sample

import androidx.compose.runtime.Composable

/** iOS has no back button. */
@Composable
internal actual fun OnBack(action: () -> Unit) = Unit
