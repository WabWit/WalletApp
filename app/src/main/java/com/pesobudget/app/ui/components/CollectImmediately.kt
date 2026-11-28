package com.pesobudget.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow

/**
 * Collects without waiting for the next dispatch. State that feeds a text field must arrive
 * this way, or fast typing can move the cursor or drop characters.
 */
@Composable
fun <T> StateFlow<T>.collectImmediately(): State<T> =
    collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)
