package ru.nto.guestmanagement.mobile.ui.login

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import ru.nto.guestmanagement.mobile.R
import ru.nto.guestmanagement.mobile.data.ApiResult
import ru.nto.guestmanagement.mobile.data.RequestsApi
import ru.nto.guestmanagement.mobile.di.AppContainer
import ru.nto.guestmanagement.mobile.ui.TestIds
import ru.nto.guestmanagement.mobile.ui.common.containerViewModel

internal class LoginViewModel(private val container: AppContainer) : ViewModel() {
    var code by mutableStateOf("")
        private set
    var checkingSession by mutableStateOf(true)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<Int?>(null)
        private set
    var loggedIn by mutableStateOf(false)
        private set
    val validCode: Boolean get() = code.matches(Regex("[A-Za-z0-9]{4}"))
    private val api = RequestsApi(container.httpClient)

    init {
        viewModelScope.launch {
            try {
                loggedIn = container.session.current() != null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = R.string.login_error_other
            } finally {
                checkingSession = false
            }
        }
    }

    fun editCode(value: String) {
        code = value
        error = null
    }

    fun submit() {
        if (!validCode || checkingSession || loading || loggedIn) return
        val submittedCode = code
        loading = true
        error = null
        viewModelScope.launch {
            try {
                when (api.auth(submittedCode)) {
                    is ApiResult.Success -> {
                        container.session.save(submittedCode)
                        loggedIn = true
                    }
                    ApiResult.Unauthorized -> error = R.string.login_error_unknown_code
                    ApiResult.Network, is ApiResult.Failure -> error = R.string.login_error_network
                    else -> error = R.string.login_error_other
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = R.string.login_error_other
            } finally {
                loading = false
            }
        }
    }
}

@Composable
fun LoginScreen(container: AppContainer, sessionExpired: Boolean, onLoggedIn: () -> Unit) {
    val model = containerViewModel { LoginViewModel(container) }
    LaunchedEffect(model.loggedIn) { if (model.loggedIn) onLoggedIn() }
    if (model.checkingSession || model.loggedIn) return

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.login_title), style = MaterialTheme.typography.headlineMedium)
            if (sessionExpired) {
                Text(stringResource(R.string.login_session_expired),
                    Modifier.testTag(TestIds.AUTH_SESSION_EXPIRED), color = MaterialTheme.colorScheme.error)
            }
            OutlinedTextField(
                value = model.code, onValueChange = model::editCode,
                label = { Text(stringResource(R.string.login_code_label)) },
                modifier = Modifier.fillMaxWidth().testTag(TestIds.AUTH_CODE),
                singleLine = true, enabled = !model.loading,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
            )
            model.error?.let {
                Text(stringResource(it), Modifier.testTag(TestIds.AUTH_ERROR), color = MaterialTheme.colorScheme.error)
            }
            if (model.loading) CircularProgressIndicator(Modifier.size(28.dp).testTag(TestIds.AUTH_LOADING))
            Button(onClick = model::submit, enabled = model.validCode && !model.loading,
                modifier = Modifier.fillMaxWidth().testTag(TestIds.AUTH_SUBMIT)) {
                Text(stringResource(R.string.login_submit))
            }
        }
    }
}
