package com.loreexe.spendy.ui

import android.app.Activity
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.loreexe.spendy.R
import com.loreexe.spendy.data.AppMode
import com.loreexe.spendy.data.LocalFinanceRepository
import com.loreexe.spendy.data.ServerRepository
import com.loreexe.spendy.data.SessionNotice
import com.loreexe.spendy.data.SessionStore
import com.loreexe.spendy.ui.accounts.AccountsScreen
import com.loreexe.spendy.ui.data.DataScreen
import com.loreexe.spendy.ui.devices.DevicesScreen
import com.loreexe.spendy.ui.categories.CategoriesScreen
import com.loreexe.spendy.ui.groups.GroupDetailScreen
import com.loreexe.spendy.ui.groups.GroupsScreen
import com.loreexe.spendy.ui.local.BiometricGate
import com.loreexe.spendy.ui.local.LocalLockPolicy
import com.loreexe.spendy.ui.local.LocalSetupScreen
import com.loreexe.spendy.ui.main.MainScreen
import com.loreexe.spendy.ui.onboarding.OnboardingScreen
import com.loreexe.spendy.ui.pairing.PairingScreen
import com.loreexe.spendy.ui.profile.ProfileScreen
import com.loreexe.spendy.ui.settings.SettingsScreen
import com.loreexe.spendy.ui.search.SearchScreen
import com.loreexe.spendy.ui.trash.TrashScreen
import com.loreexe.spendy.ui.server.ServerFlowScreen
import com.loreexe.spendy.ui.update.UpdateOverlay
import com.loreexe.spendy.ui.update.UpdateViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.URI
import javax.inject.Inject

object Routes {
    const val ONBOARDING = "onboarding"
    const val SERVER = "server"
    const val ADD_ACCOUNT = "add-account"
    const val LOCAL_SETUP = "local-setup"
    const val LOCAL_GATE = "local-gate"
    const val MAIN = "main"
    const val ACCOUNTS = "accounts"
    const val CATEGORIES = "categories"
    const val GROUPS = "groups"
    const val GROUP_DETAIL = "groups/{groupId}"
    const val SEARCH = "search"
    const val TRASH = "trash"
    const val DATA = "data"
    const val PROFILE = "profile"
    const val SETTINGS = "settings"
    const val DEVICES = "devices"
    const val PAIRING = "pairing"
    const val PAIRING_LOGIN = "pairing-login"
}

@HiltViewModel
class StartViewModel @Inject constructor(
    private val sessionStore: SessionStore,
    private val localFinanceRepository: LocalFinanceRepository,
    private val serverRepository: ServerRepository,
) : ViewModel() {
    private val _start = MutableStateFlow<String?>(null)
    val start: StateFlow<String?> = _start.asStateFlow()

    private val _lastServer = MutableStateFlow<String?>(null)
    val lastServer: StateFlow<String?> = _lastServer.asStateFlow()

    /** Avvisi di fine sessione (scadenza token, dispositivo revocato): una tantum. */
    val sessionNotice: StateFlow<SessionNotice?> = sessionStore.sessionNotice

    fun consumeSessionNotice() = sessionStore.consumeSessionNotice()

    /** true se esiste un account attivo (dopo login, cambio utente o uscita). */
    fun hasSession(): Boolean = sessionStore.token != null

    private val _localArchiveActive = MutableStateFlow(false)
    val localArchiveActive: StateFlow<Boolean> = _localArchiveActive.asStateFlow()

    /** true se l'app è in modalità archivio locale con un profilo creato. */
    fun refreshLocalArchiveState() {
        viewModelScope.launch {
            _localArchiveActive.value =
                sessionStore.lastMode == AppMode.LOCAL && localFinanceRepository.hasProfile()
        }
    }

    /** Uscita dall'account attivo dal menu della top bar (DC-114). */
    fun logout(onDone: () -> Unit) {
        viewModelScope.launch {
            serverRepository.logout()
            onDone()
        }
    }

    init {
        viewModelScope.launch {
            _lastServer.value = sessionStore.lastServerOrigin?.let { origin ->
                runCatching { URI(origin).host ?: origin }.getOrDefault(origin)
            }
            val localActive =
                sessionStore.lastMode == AppMode.LOCAL && localFinanceRepository.hasProfile()
            _localArchiveActive.value = localActive
            _start.value = when {
                localActive -> Routes.LOCAL_GATE
                sessionStore.token != null -> Routes.MAIN
                else -> Routes.ONBOARDING
            }
        }
    }
}

@Composable
fun AppNavHost(
    viewModel: StartViewModel = hiltViewModel(),
    updateViewModel: UpdateViewModel = hiltViewModel(),
) {
    val start by viewModel.start.collectAsStateWithLifecycle()
    val lastServer by viewModel.lastServer.collectAsStateWithLifecycle()
    val localArchiveActive by viewModel.localArchiveActive.collectAsStateWithLifecycle()
    val sessionNotice by viewModel.sessionNotice.collectAsStateWithLifecycle()
    val update by updateViewModel.release.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val destination = start
    if (destination == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    // Al primo ingresso in Main (anche dopo login) ripete il controllo update
    // se all'avvio non c'era ancora un profilo.
    LaunchedEffect(currentRoute) {
        if (currentRoute == Routes.MAIN) updateViewModel.check()
    }
    val canShowUpdate = currentRoute != null && currentRoute !in setOf(
        Routes.ONBOARDING,
        Routes.SERVER,
        Routes.ADD_ACCOUNT,
        Routes.LOCAL_SETUP,
        Routes.LOCAL_GATE,
        Routes.PAIRING_LOGIN,
    )

    var loginNotice by rememberSaveable { mutableStateOf<String?>(null) }
    var removedGroupId by rememberSaveable { mutableStateOf<Int?>(null) }

    // Dopo login, cambio account o uscita si riparte con uno stack pulito: così
    // i ViewModel vengono ricreati e leggono il profilo attivo dal SessionStore.
    // (Activity.recreate() non va bene: Navigation ripristina il back stack salvato.)
    val goHome = {
        loginNotice = null
        val target = if (viewModel.hasSession()) Routes.MAIN else Routes.ONBOARDING
        navController.navigate(target) {
            popUpTo(0)
        }
    }

    // Sessione scaduta/revocata: rimuove il profilo (già fatto da AccountRepository)
    // e porta a una schermata chiara di nuovo accesso o al profilo rimasto.
    LaunchedEffect(sessionNotice?.id) {
        val event = sessionNotice ?: return@LaunchedEffect
        viewModel.consumeSessionNotice()
        if (viewModel.hasSession()) {
            Toast.makeText(context, event.message, Toast.LENGTH_LONG).show()
            loginNotice = null
            navController.navigate(Routes.MAIN) { popUpTo(0) }
        } else {
            loginNotice = event.message
            navController.navigate(Routes.SERVER) { popUpTo(0) }
        }
    }

    // Blocco biometrico dell'archivio locale dopo >= 60s in background (AND-SYS-02).
    LaunchedEffect(currentRoute) { viewModel.refreshLocalArchiveState() }
    var localLocked by rememberSaveable { mutableStateOf(false) }
    var localBackgroundAt by rememberSaveable { mutableStateOf(-1L) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentRouteState = rememberUpdatedState(currentRoute)
    DisposableEffect(lifecycleOwner, localArchiveActive) {
        val activity = context as? Activity
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    // La rotazione non è un passaggio in background: il timestamp
                    // resta -1 e lo stato bloccato sopravvive con rememberSaveable.
                    if (localArchiveActive &&
                        !localLocked &&
                        activity?.isChangingConfigurations != true
                    ) {
                        localBackgroundAt = SystemClock.elapsedRealtime()
                    }
                }
                Lifecycle.Event.ON_START -> {
                    val startedAt = localBackgroundAt
                    if (localArchiveActive &&
                        !localLocked &&
                        startedAt >= 0 &&
                        currentRouteState.value != Routes.LOCAL_GATE &&
                        LocalLockPolicy.shouldLock(SystemClock.elapsedRealtime() - startedAt)
                    ) {
                        localLocked = true
                    }
                    localBackgroundAt = -1L
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val showLocalLock = localLocked &&
        localArchiveActive &&
        currentRoute != Routes.LOCAL_GATE

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(navController = navController, startDestination = destination) {
        composable(Routes.ONBOARDING) {
            OnboardingScreen(
                onServer = { navController.navigate(Routes.SERVER) },
                onLocal = { navController.navigate(Routes.LOCAL_SETUP) },
                onPairing = { navController.navigate(Routes.PAIRING_LOGIN) },
                lastServer = lastServer,
            )
        }
        composable(Routes.SERVER) {
            ServerFlowScreen(
                onBack = { navController.popBackStack() },
                onLoggedIn = { goHome() },
                onPairing = { navController.navigate(Routes.PAIRING_LOGIN) },
                notice = loginNotice,
            )
        }
        composable(Routes.ADD_ACCOUNT) {
            ServerFlowScreen(
                addAccount = true,
                onBack = { navController.popBackStack() },
                onLoggedIn = { goHome() },
                onPairing = { navController.navigate(Routes.PAIRING_LOGIN) },
            )
        }
        composable(Routes.PAIRING_LOGIN) {
            PairingScreen(
                standalone = true,
                onBack = { navController.popBackStack() },
                onPaired = { goHome() },
            )
        }
        composable(Routes.LOCAL_SETUP) {
            LocalSetupScreen(
                onCreated = {
                    navController.navigate(Routes.LOCAL_GATE) {
                        popUpTo(Routes.LOCAL_SETUP) { inclusive = true }
                    }
                },
            )
        }
        composable(Routes.LOCAL_GATE) {
            BiometricGate(
                onUnlocked = {
                    localLocked = false
                    localBackgroundAt = -1L
                    navController.navigate(Routes.MAIN) {
                        popUpTo(0)
                    }
                },
            )
        }
        composable(Routes.MAIN) {
            MainScreen(
                onAccounts = { navController.navigate(Routes.ACCOUNTS) },
                onCategories = { navController.navigate(Routes.CATEGORIES) },
                onSearch = { navController.navigate(Routes.SEARCH) },
                onTrash = { navController.navigate(Routes.TRASH) },
                onData = { navController.navigate(Routes.DATA) },
                onProfile = { navController.navigate(Routes.PROFILE) },
                onSettings = { navController.navigate(Routes.SETTINGS) },
                onGroups = { navController.navigate(Routes.GROUPS) },
                onLogout = { viewModel.logout { goHome() } },
            )
        }
        composable(Routes.GROUPS) {
            GroupsScreen(
                onBack = { navController.popBackStack() },
                onOpenGroup = { groupId ->
                    navController.navigate("groups/$groupId")
                },
                removedGroupId = removedGroupId,
                onRemovedConsumed = { removedGroupId = null },
            )
        }
        composable(
            route = Routes.GROUP_DETAIL,
            arguments = listOf(navArgument("groupId") { type = NavType.IntType }),
        ) { entry ->
            GroupDetailScreen(
                groupId = entry.arguments?.getInt("groupId") ?: 0,
                onBack = { navController.popBackStack() },
                onGroupExited = { groupId ->
                    removedGroupId = groupId
                    navController.popBackStack()
                },
            )
        }
        composable(Routes.ACCOUNTS) {
            AccountsScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.CATEGORIES) {
            CategoriesScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.SEARCH) {
            SearchScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.TRASH) {
            TrashScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.DATA) {
            DataScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.PROFILE) {
            ProfileScreen(
                onBack = { navController.popBackStack() },
                onAddAccount = { navController.navigate(Routes.ADD_ACCOUNT) },
                onSessionChanged = { goHome() },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onProfile = { navController.navigate(Routes.PROFILE) },
                onDevices = { navController.navigate(Routes.DEVICES) },
                onPairing = { navController.navigate(Routes.PAIRING) },
                onData = { navController.navigate(Routes.DATA) },
            )
        }
        composable(Routes.DEVICES) {
            DevicesScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.PAIRING) {
            PairingScreen(
                onBack = { navController.popBackStack() },
                onPaired = { goHome() },
            )
        }
        }

        if (showLocalLock) {
            BackHandler(enabled = true) { /* il blocco richiede la biometria */ }
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                BiometricGate(
                    onUnlocked = {
                        localLocked = false
                        localBackgroundAt = -1L
                    },
                )
            }
        }
    }

    if (canShowUpdate && !showLocalLock) {
        update?.let { release ->
            UpdateOverlay(
                release = release,
                onDownload = {
                    runCatching { uriHandler.openUri(release.url) }
                        .onSuccess { updateViewModel.dismissForSession() }
                        .onFailure {
                            Toast.makeText(
                                context,
                                context.getString(R.string.update_open_failed),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                },
                onIgnore = updateViewModel::ignore,
                onDismiss = updateViewModel::dismissForSession,
            )
        }
    }
}
