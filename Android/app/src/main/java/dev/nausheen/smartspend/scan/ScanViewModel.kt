package dev.nausheen.smartspend.scan

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nausheen.smartspend.data.ExpenseRepository
import dev.nausheen.smartspend.data.ScanRepository
import dev.nausheen.smartspend.data.GroupRepository
import dev.nausheen.smartspend.data.model.ExpenseIn
import dev.nausheen.smartspend.data.model.GroupDetail
import dev.nausheen.smartspend.data.model.GroupExpenseIn
import dev.nausheen.smartspend.data.model.GroupSummary
import dev.nausheen.smartspend.data.model.ScanResult
import dev.nausheen.smartspend.data.network.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface ScanUiState {
    data object Idle : ScanUiState
    data object Loading : ScanUiState
    data class Success(val result: ScanResult) : ScanUiState
    data class Error(val message: String) : ScanUiState
}

/** "Split in a group" flow: pick a group, then fill in the split. */
data class GroupSplitState(
    val picking: Boolean = false,
    val loading: Boolean = false,
    val groups: List<GroupSummary> = emptyList(),
    /** Set once a group is picked; the expense dialog opens for it. */
    val group: GroupDetail? = null,
    val error: String? = null,
)

class ScanViewModel(
    private val repository: ScanRepository = ScanRepository(),
    private val expenseRepository: ExpenseRepository = ExpenseRepository(),
    private val groupRepository: GroupRepository = GroupRepository(),
) : ViewModel() {

    private val _state = MutableStateFlow<ScanUiState>(ScanUiState.Idle)
    val state: StateFlow<ScanUiState> = _state.asStateFlow()

    /** One-shot confirmation text shown after an add-to-expense / split action. */
    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage: StateFlow<String?> = _actionMessage.asStateFlow()

    /** True while an add-to-expense / split request is running, so the buttons
     *  can disable and a second tap can't create a duplicate record. */
    private val _actionInProgress = MutableStateFlow(false)
    val actionInProgress: StateFlow<Boolean> = _actionInProgress.asStateFlow()

    fun scan(context: Context, uri: Uri, accessToken: String?) {
        if (accessToken.isNullOrBlank()) {
            _state.value = ScanUiState.Error("Not signed in")
            return
        }
        _state.value = ScanUiState.Loading
        viewModelScope.launch {
            repository.scan(context, uri, accessToken)
                .onSuccess { _state.value = ScanUiState.Success(it) }
                .onFailure { _state.value = ScanUiState.Error(it.message ?: "Scan failed") }
        }
    }

    /** Turn the scanned receipt into a single expense (merchant + total + the
     *  most common item category). */
    fun addToExpenses(result: ScanResult, accessToken: String?) {
        if (accessToken.isNullOrBlank() || _actionInProgress.value) return
        val amount = result.totalAmount ?: result.items.sumOf { it.amount }
        val category = result.items.mapNotNull { it.category }
            .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: "Other"
        val title = result.merchantName ?: "Scanned receipt"
        _actionInProgress.value = true
        viewModelScope.launch {
            expenseRepository.create(accessToken, ExpenseIn(title, amount, category, note = "From receipt scan"))
                .onSuccess { _actionMessage.value = "Added to expenses" }
                .onFailure { _actionMessage.value = "Could not add: ${it.message}" }
            _actionInProgress.value = false
        }
    }

    private val _groupSplit = MutableStateFlow(GroupSplitState())
    val groupSplit: StateFlow<GroupSplitState> = _groupSplit.asStateFlow()

    fun startGroupSplit(accessToken: String?) {
        if (accessToken.isNullOrBlank() || _actionInProgress.value) return
        _groupSplit.value = GroupSplitState(picking = true, loading = true)
        viewModelScope.launch {
            groupRepository.list(accessToken)
                .onSuccess { list -> _groupSplit.value = _groupSplit.value.copy(loading = false, groups = list) }
                .onFailure { e -> _groupSplit.value = _groupSplit.value.copy(loading = false, error = e.userMessage()) }
        }
    }

    fun pickGroup(accessToken: String?, groupId: String) {
        if (accessToken.isNullOrBlank()) return
        _groupSplit.value = _groupSplit.value.copy(loading = true, error = null)
        viewModelScope.launch {
            groupRepository.get(accessToken, groupId)
                .onSuccess { g -> _groupSplit.value = GroupSplitState(group = g) }
                .onFailure { e -> _groupSplit.value = _groupSplit.value.copy(loading = false, error = e.userMessage()) }
        }
    }

    fun cancelGroupSplit() { _groupSplit.value = GroupSplitState() }

    /** Save the receipt as a group expense (linked to the saved receipt row). */
    fun submitGroupSplit(accessToken: String?, body: GroupExpenseIn) {
        val group = _groupSplit.value.group ?: return
        if (accessToken.isNullOrBlank() || _actionInProgress.value) return
        _actionInProgress.value = true
        _groupSplit.value = _groupSplit.value.copy(error = null)
        viewModelScope.launch {
            groupRepository.addExpense(accessToken, group.id, body)
                .onSuccess {
                    _groupSplit.value = GroupSplitState()
                    _actionMessage.value = "Added to ${group.name}"
                }
                .onFailure { e -> _groupSplit.value = _groupSplit.value.copy(error = e.userMessage()) }
            _actionInProgress.value = false
        }
    }

    fun clearActionMessage() { _actionMessage.value = null }

    fun reset() {
        _state.value = ScanUiState.Idle
        _actionMessage.value = null
        _actionInProgress.value = false
        _groupSplit.value = GroupSplitState()
    }
}
