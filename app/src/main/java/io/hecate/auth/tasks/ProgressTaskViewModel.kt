package io.hecate.auth.tasks

import androidx.lifecycle.ViewModel
import io.hecate.auth.database.ProgressMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ProgressTaskViewModel: ViewModel() {

    private val mProgressTaskState = MutableStateFlow<ProgressTaskState>(ProgressTaskState.Hide)
    val progressTaskState: StateFlow<ProgressTaskState> = mProgressTaskState.asStateFlow()

    fun show(value: ProgressMessage) {
        mProgressTaskState.value = ProgressTaskState.Show(value)
    }

    fun hide() {
        mProgressTaskState.value = ProgressTaskState.Hide
    }

    sealed class ProgressTaskState {
        data class Show(val value: ProgressMessage): ProgressTaskState()
        object Hide: ProgressTaskState()
    }
}