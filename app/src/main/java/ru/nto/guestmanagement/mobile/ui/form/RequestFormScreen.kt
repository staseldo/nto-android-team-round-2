package ru.nto.guestmanagement.mobile.ui.form

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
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
import ru.nto.guestmanagement.mobile.ui.common.containerViewModel

internal class RequestFormViewModel(private val container: AppContainer) : ViewModel() {
    var values by mutableStateOf(FormValues())
        private set
    var clientErrors by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    var serverErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var commonError by mutableStateOf<Int?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var created by mutableStateOf(false)
        private set
    var sessionExpired by mutableStateOf(false)
        private set
    private var attempted = false
    private val api = RequestsApi(container.httpClient)

    init {
        viewModelScope.launch {
            container.session.code.catch { if (it !is IOException) throw it }.collect { code ->
                if (code == null) sessionExpired = true
            }
        }
    }

    fun edit(field: String, text: String) {
        if (loading) return
        values = when (field) {
            "fullName" -> values.copy(fullName = text)
            "phone" -> values.copy(phone = text)
            "organization" -> values.copy(organization = text)
            "purpose" -> values.copy(purpose = text)
            "date" -> values.copy(date = text)
            "validFrom" -> values.copy(validFrom = text)
            "validTo" -> values.copy(validTo = text)
            else -> return
        }
        serverErrors = serverErrors - field
        commonError = null
        if (attempted) clientErrors = validateForm(values, container.timeProvider.now()).errors
    }

    fun submit() {
        if (loading || created || sessionExpired) return
        attempted = true
        val validation = validateForm(values, container.timeProvider.now())
        clientErrors = validation.errors
        commonError = null
        val body = validation.body ?: return
        loading = true
        viewModelScope.launch {
            try {
                val code = container.session.current()
                if (code == null) {
                    expireSession()
                    return@launch
                }
                when (val result = api.create(code, body)) {
                    is ApiResult.Success -> created = true
                    is ApiResult.FieldErrors -> serverErrors = result.errors
                    is ApiResult.Conflict -> commonError = R.string.form_error_duplicate
                    ApiResult.Unauthorized -> expireSession()
                    ApiResult.Network, is ApiResult.Failure -> commonError = R.string.form_error_network
                    else -> commonError = R.string.form_error_other
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                commonError = R.string.form_error_other
            } finally {
                loading = false
            }
        }
    }

    private suspend fun expireSession() {
        container.session.clear()
        sessionExpired = true
    }
}

@Composable
fun RequestFormScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onCreated: () -> Unit,
    onSessionExpired: () -> Unit,
) {
    val model = containerViewModel { RequestFormViewModel(container) }
    LaunchedEffect(model.created, model.sessionExpired) {
        if (model.sessionExpired) onSessionExpired() else if (model.created) onCreated()
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton(onClick = onBack, modifier = Modifier.testTag(TestIds.FORM_BACK)) {
                    Text(stringResource(R.string.action_back))
                }
                Text(stringResource(R.string.form_title), style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormField(model, "fullName", model.values.fullName, R.string.form_full_name,
                    TestIds.FORM_FULL_NAME, TestIds.FORM_ERROR_FULL_NAME)
                FormField(model, "phone", model.values.phone, R.string.form_phone,
                    TestIds.FORM_PHONE, TestIds.FORM_ERROR_PHONE, KeyboardType.Phone)
                FormField(model, "organization", model.values.organization, R.string.form_organization,
                    TestIds.FORM_ORGANIZATION, TestIds.FORM_ERROR_ORGANIZATION)
                FormField(model, "purpose", model.values.purpose, R.string.form_purpose,
                    TestIds.FORM_PURPOSE, TestIds.FORM_ERROR_PURPOSE, singleLine = false)
                FormField(model, "date", model.values.date, R.string.form_date,
                    TestIds.FORM_DATE, TestIds.FORM_ERROR_DATE)
                FormField(model, "validFrom", model.values.validFrom, R.string.form_time_from,
                    TestIds.FORM_TIME_FROM, TestIds.FORM_ERROR_VALID_FROM)
                FormField(model, "validTo", model.values.validTo, R.string.form_time_to,
                    TestIds.FORM_TIME_TO, TestIds.FORM_ERROR_VALID_TO)
                model.commonError?.let {
                    Text(stringResource(it), Modifier.testTag(TestIds.FORM_ERROR_COMMON), color = MaterialTheme.colorScheme.error)
                }
                if (model.loading) CircularProgressIndicator(Modifier.size(28.dp).testTag(TestIds.FORM_LOADING))
                Button(onClick = model::submit, enabled = !model.loading,
                    modifier = Modifier.fillMaxWidth().testTag(TestIds.FORM_SUBMIT)) {
                    Text(stringResource(R.string.form_submit))
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun FormField(
    model: RequestFormViewModel, key: String, value: String, label: Int,
    tag: String, errorTag: String, keyboardType: KeyboardType = KeyboardType.Text, singleLine: Boolean = true,
) {
    val error = model.serverErrors[key] ?: model.clientErrors[key]?.let { stringResource(it) }
    Column {
        OutlinedTextField(value = value, onValueChange = { model.edit(key, it) },
            label = { Text(stringResource(label)) }, modifier = Modifier.fillMaxWidth().testTag(tag),
            enabled = !model.loading, singleLine = singleLine, minLines = 1, maxLines = if (singleLine) 1 else 3,
            isError = error != null, keyboardOptions = KeyboardOptions(keyboardType = keyboardType))
        if (error != null) Text(error, Modifier.padding(top = 2.dp).testTag(errorTag),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}
