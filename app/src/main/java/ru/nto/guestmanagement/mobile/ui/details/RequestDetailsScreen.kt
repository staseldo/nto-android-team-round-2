package ru.nto.guestmanagement.mobile.ui.details

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.*
import ru.nto.guestmanagement.mobile.di.AppContainer
import ru.nto.guestmanagement.mobile.ui.TestIds
import ru.nto.guestmanagement.mobile.ui.common.StatusLabel
import ru.nto.guestmanagement.mobile.ui.common.containerViewModel
import ru.nto.guestmanagement.mobile.ui.refresh.RefreshGate
import ru.nto.guestmanagement.mobile.ui.refresh.ResumeEffect

internal class RequestDetailsViewModel(private val container: AppContainer, private val requestId: Long) : ViewModel() {
    private val api = RequestsApi(container.httpClient)
    private val gate = RefreshGate()
    private var refreshVersion = 0
    var details by mutableStateOf<RequestDetails?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf(false)
        private set
    var offline by mutableStateOf(false)
        private set
    var cancelling by mutableStateOf(false)
        private set
    var confirming by mutableStateOf(false)
        private set
    var cancelError by mutableStateOf<Int?>(null)
        private set
    var sessionExpired by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            container.session.code.catch { if (it !is IOException) throw it }.collect { code ->
                if (code == null) sessionExpired = true
            }
        }
    }

    fun refresh() {
        if (sessionExpired || cancelling) return
        val version = refreshVersion
        gate.launch(viewModelScope) {
            loading = true
            try {
                val code = container.session.current()
                if (code == null) {
                    expireSession()
                    return@launch
                }
                when (val result = api.get(code, requestId)) {
                    is ApiResult.Success -> {
                        details = result.value
                        error = false
                        offline = false
                        if (result.value.status != RequestStatus.PENDING) confirming = false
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
        error = details == null
        offline = details != null
    }

    fun askCancel() {
        if (!cancelling && details?.status == RequestStatus.PENDING) confirming = true
    }

    fun dismissCancel() { confirming = false }

    fun confirmCancel() {
        if (!confirming || cancelling || details?.status != RequestStatus.PENDING || sessionExpired) return
        confirming = false
        cancelling = true
        cancelError = null
        refreshVersion++
        gate.cancel()
        loading = false
        viewModelScope.launch {
            var reload = false
            try {
                val code = container.session.current()
                if (code == null) {
                    expireSession()
                    return@launch
                }
                when (val result = api.cancel(code, requestId)) {
                    is ApiResult.Success -> {
                        details = result.value
                        error = false
                        offline = false
                    }
                    is ApiResult.Conflict -> {
                        cancelError = R.string.details_cancel_conflict
                        reload = true
                    }
                    ApiResult.Unauthorized -> expireSession()
                    ApiResult.Network, is ApiResult.Failure -> cancelError = R.string.details_cancel_network
                    else -> cancelError = R.string.details_cancel_other
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                cancelError = R.string.details_cancel_other
            } finally {
                cancelling = false
            }
            if (reload) refresh()
        }
    }

    private suspend fun expireSession() {
        container.session.clear()
        sessionExpired = true
        confirming = false
    }

    override fun onCleared() { gate.cancel() }
}

@Composable
fun RequestDetailsScreen(
    container: AppContainer,
    requestId: Long,
    onBack: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val model = containerViewModel { RequestDetailsViewModel(container, requestId) }
    LaunchedEffect(model.sessionExpired) { if (model.sessionExpired) onSessionExpired() }
    ResumeEffect { model.refresh() }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton(onClick = onBack, modifier = Modifier.testTag(TestIds.DETAILS_BACK)) {
                    Text(stringResource(R.string.action_back))
                }
                Text(stringResource(R.string.details_title), style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = model::refresh, enabled = !model.cancelling,
                    modifier = Modifier.testTag(TestIds.DETAILS_REFRESH)) {
                    Text(stringResource(R.string.action_refresh))
                }
            }
            if (model.loading || model.cancelling) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (model.error) {
                Text(stringResource(R.string.details_error), Modifier.testTag(TestIds.DETAILS_ERROR),
                    color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = model::refresh, enabled = !model.loading,
                    modifier = Modifier.testTag(TestIds.DETAILS_RETRY)) {
                    Text(stringResource(R.string.action_retry))
                }
            }
            if (model.offline) Text(stringResource(R.string.offline), Modifier.testTag(TestIds.DETAILS_OFFLINE),
                color = MaterialTheme.colorScheme.error)
            val details = model.details
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (details != null) {
                    DetailValue(R.string.details_label_id, details.id.toString(), TestIds.DETAILS_ID)
                    DetailValue(R.string.details_label_name, details.fullName, TestIds.DETAILS_NAME)
                    DetailValue(R.string.details_label_phone, details.phone, TestIds.DETAILS_PHONE)
                    details.organization?.takeIf { it.isNotBlank() }?.let {
                        DetailValue(R.string.details_label_organization, it, TestIds.DETAILS_ORGANIZATION)
                    }
                    DetailValue(R.string.details_label_purpose, details.purpose, TestIds.DETAILS_PURPOSE)
                    DetailValue(R.string.details_label_from, formatDateTime(details.validFrom), TestIds.DETAILS_VALID_FROM)
                    DetailValue(R.string.details_label_to, formatDateTime(details.validTo), TestIds.DETAILS_VALID_TO)
                    Column {
                        Text(stringResource(R.string.details_label_status), style = MaterialTheme.typography.labelSmall)
                        StatusLabel(details.status, TestIds.DETAILS_STATUS)
                    }
                    DetailValue(R.string.details_label_created, formatDateTime(details.createdAt), TestIds.DETAILS_CREATED_AT)
                    DetailValue(R.string.details_label_updated, formatDateTime(details.updatedAt), TestIds.DETAILS_UPDATED_AT)
                    if (details.status == RequestStatus.REJECTED) {
                        DetailValue(R.string.details_label_comment, details.comment.orEmpty(), TestIds.DETAILS_COMMENT)
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
            model.cancelError?.let {
                Text(stringResource(it), Modifier.padding(vertical = 4.dp).testTag(TestIds.DETAILS_CANCEL_ERROR),
                    color = MaterialTheme.colorScheme.error)
            }
            if (details?.status == RequestStatus.PENDING) {
                Button(onClick = model::askCancel, enabled = !model.cancelling,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag(TestIds.DETAILS_CANCEL)) {
                    Text(stringResource(R.string.details_cancel))
                }
            }
        }
    }
    if (model.confirming) {
        AlertDialog(onDismissRequest = model::dismissCancel,
            title = { Text(stringResource(R.string.details_cancel_title)) },
            text = { Text(stringResource(R.string.details_cancel_text)) },
            confirmButton = {
                TextButton(onClick = model::confirmCancel, modifier = Modifier.testTag(TestIds.DETAILS_CANCEL_CONFIRM)) {
                    Text(stringResource(R.string.details_cancel))
                }
            },
            dismissButton = {
                TextButton(onClick = model::dismissCancel, modifier = Modifier.testTag(TestIds.DETAILS_CANCEL_DISMISS)) {
                    Text(stringResource(R.string.action_back))
                }
            })
    }
}

@Composable
private fun DetailValue(label: Int, value: String, tag: String) {
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.testTag(tag), style = MaterialTheme.typography.bodyLarge)
    }
}
