package ru.nto.guestmanagement.mobile.ui.list

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.*
import ru.nto.guestmanagement.mobile.di.AppContainer
import ru.nto.guestmanagement.mobile.ui.TestIds
import ru.nto.guestmanagement.mobile.ui.common.StatusLabel
import ru.nto.guestmanagement.mobile.ui.common.containerViewModel
import ru.nto.guestmanagement.mobile.ui.refresh.RefreshGate
import ru.nto.guestmanagement.mobile.ui.refresh.ResumeEffect

internal class RequestListViewModel(private val container: AppContainer) : ViewModel() {
    private val api = RequestsApi(container.httpClient)
    private val gate = RefreshGate()
    private var refreshVersion = 0
    var filter by mutableStateOf<RequestStatus?>(null)
        private set
    var requests by mutableStateOf<List<RequestSummary>?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)
        private set
    var offline by mutableStateOf(false)
        private set
    var sessionExpired by mutableStateOf(false)
        private set
    var loggedOut by mutableStateOf(false)
        private set
    var leaving by mutableStateOf(false)
        private set

    fun selectFilter(status: RequestStatus?) {
        if (leaving || status == filter) return
        refreshVersion++
        gate.cancel()
        filter = status
        refresh()
    }

    fun refresh() {
        if (leaving) return
        val version = refreshVersion
        gate.launch(viewModelScope) {
            loading = true
            try {
                val code = container.session.current()
                if (code == null) {
                    expireSession()
                    return@launch
                }
                when (val result = api.list(code, filter)) {
                    is ApiResult.Success -> {
                        requests = result.value
                        error = false
                        offline = false
                    }
                    ApiResult.Unauthorized -> expireSession()
                    else -> showLoadError()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showLoadError()
            } finally {
                if (version == refreshVersion) loading = false
            }
        }
    }

    private fun showLoadError() {
        error = requests == null
        offline = requests != null
    }

    private suspend fun expireSession() {
        leaving = true
        try {
            container.session.clear()
            sessionExpired = true
        } finally {
            if (!sessionExpired) leaving = false
        }
    }

    fun logout() {
        if (leaving) return
        leaving = true
        refreshVersion++
        gate.cancel()
        loading = false
        viewModelScope.launch {
            try {
                container.session.clear()
                loggedOut = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                leaving = false
                showLoadError()
            }
        }
    }

    override fun onCleared() { gate.cancel() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RequestListScreen(
    container: AppContainer,
    onOpenDetails: (Long) -> Unit,
    onAddRequest: () -> Unit,
    onLogout: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val model = containerViewModel { RequestListViewModel(container) }
    LaunchedEffect(model.sessionExpired, model.loggedOut) {
        if (model.sessionExpired) onSessionExpired() else if (model.loggedOut) onLogout()
    }
    ResumeEffect { model.refresh() }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(stringResource(R.string.list_title), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = model::logout, modifier = Modifier.testTag(TestIds.REQUESTS_LOGOUT)) {
                    Text(stringResource(R.string.action_logout))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = model::refresh, enabled = !model.loading,
                    modifier = Modifier.weight(1f).testTag(TestIds.REQUESTS_REFRESH)) {
                    Text(stringResource(R.string.action_refresh))
                }
                Button(onClick = { if (!model.leaving) onAddRequest() }, enabled = !model.leaving, modifier = Modifier.weight(1f).testTag(TestIds.REQUESTS_ADD),
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(stringResource(R.string.action_add))
                }
            }
            val filters = listOf(
                Triple(null, R.string.filter_all, TestIds.REQUESTS_FILTER_ALL),
                Triple(RequestStatus.PENDING, R.string.filter_pending, TestIds.REQUESTS_FILTER_PENDING),
                Triple(RequestStatus.APPROVED, R.string.filter_approved, TestIds.REQUESTS_FILTER_APPROVED),
                Triple(RequestStatus.REJECTED, R.string.filter_rejected, TestIds.REQUESTS_FILTER_REJECTED),
                Triple(RequestStatus.CANCELLED, R.string.filter_cancelled, TestIds.REQUESTS_FILTER_CANCELLED),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                filters.forEach { (status, label, tag) ->
                    FilterChip(selected = model.filter == status, onClick = { model.selectFilter(status) },
                        label = { Text(stringResource(label)) }, modifier = Modifier.testTag(tag))
                }
            }
            if (model.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 2.dp))
            if (model.error) Text(stringResource(R.string.list_error),
                Modifier.testTag(TestIds.REQUESTS_ERROR), color = MaterialTheme.colorScheme.error)
            if (model.offline) Text(stringResource(R.string.offline),
                Modifier.testTag(TestIds.REQUESTS_OFFLINE), color = MaterialTheme.colorScheme.error)
            val requests = model.requests
            if (requests != null && requests.isEmpty()) {
                Text(stringResource(R.string.list_empty), Modifier.padding(vertical = 16.dp).testTag(TestIds.REQUESTS_EMPTY))
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 8.dp)) {
                itemsIndexed(requests.orEmpty(), key = { _, request -> request.id }) { index, request ->
                    RequestCard(request, index) { if (!model.leaving) onOpenDetails(request.id) }
                }
            }
        }
    }
}

@Composable
private fun RequestCard(request: RequestSummary, index: Int, onOpen: () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag(TestIds.requestsPos(index))
        .semantics(mergeDescendants = false) { onClick { onOpen(); true } }
        .pointerInput(onOpen) { detectTapGestures { onOpen() } }) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(request.fullName, Modifier.testTag(TestIds.REQUEST_NAME), style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDate(request.validFrom), Modifier.testTag(TestIds.REQUEST_DATE))
                Text(formatInterval(request.validFrom, request.validTo), Modifier.testTag(TestIds.REQUEST_TIME))
            }
            StatusLabel(request.status, TestIds.REQUEST_STATUS)
        }
    }
}
