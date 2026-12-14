package com.loreexe.spendy.ui.main

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.loreexe.spendy.R
import com.loreexe.spendy.data.AppMode
import com.loreexe.spendy.data.model.DashboardData
import com.loreexe.spendy.data.model.SeriesData
import com.loreexe.spendy.data.model.SeriesPoint
import com.loreexe.spendy.ui.automations.AutomationsScreen
import com.loreexe.spendy.ui.components.LocalBottomBarInset
import com.loreexe.spendy.ui.components.RefreshWhenActive
import com.loreexe.spendy.ui.components.SpendyDashboardSkeleton
import com.loreexe.spendy.ui.components.ProfileAvatar
import com.loreexe.spendy.ui.components.SpendyBottomBar
import com.loreexe.spendy.ui.components.SpendyBottomBarItem
import com.loreexe.spendy.ui.investments.InvestmentsScreen
import com.loreexe.spendy.ui.movements.MovementsScreen
import com.loreexe.spendy.ui.savings.SavingsScreen
import com.loreexe.spendy.ui.theme.LocalSpendySemanticColors
import com.loreexe.spendy.util.formatCents
import com.loreexe.spendy.util.formatIsoDateItalian
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val MainTabs = listOf(
    SpendyBottomBarItem(R.string.nav_home, R.drawable.ic_lucide_house),
    SpendyBottomBarItem(R.string.nav_movements, R.drawable.ic_lucide_receipt_text),
    SpendyBottomBarItem(R.string.nav_savings, R.drawable.ic_lucide_piggy_bank),
    SpendyBottomBarItem(R.string.nav_investments, R.drawable.ic_lucide_trending_up),
    SpendyBottomBarItem(R.string.automations_title, R.drawable.ic_lucide_clock),
)

/**
 * Shell principale dell'app (DC-114).
 *
 * Bottom bar a cinque voci — Home, Movimenti, Salvadanai, Investimenti,
 * Automazioni — con top bar unica: brand a sinistra e avatar a destra con il
 * menu rapido (Profilo, Impostazioni, Import/Export, Cestino, Ricerca, Esci).
 * La tab «Altro» non esiste più: Conti si raggiunge dal portafoglio in Home e
 * le automazioni sono una destinazione di primo livello.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    onAccounts: () -> Unit = {},
    onCategories: () -> Unit = {},
    onSearch: () -> Unit = {},
    onTrash: () -> Unit = {},
    onData: () -> Unit = {},
    onProfile: () -> Unit = {},
    onSettings: () -> Unit = {},
    onGroups: () -> Unit = {},
    onLogout: () -> Unit = {},
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tabs = MainTabs
    val pagerState = rememberPagerState(pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    // Tipo richiesto dalle azioni rapide della Home: la tab Movimenti apre il
    // dialogo già impostato (nessun form duplicato).
    var pendingMovementKind by remember { mutableStateOf<String?>(null) }

    // Al ritorno da Profilo la composizione viene ricreata: rilegge foto e
    // identità senza duplicare il caricamento della dashboard.
    LaunchedEffect(Unit) { viewModel.refreshUser() }
    // Home attiva (primo avvio, risveglio, ritorno da altre schermate o
    // cambio tab): ricarica saldi, grafici e ultimi movimenti (AND-FIN-01).
    RefreshWhenActive(active = pagerState.currentPage == 0) { viewModel.onActive() }

    val openNewMovement: (String) -> Unit = { kind ->
        pendingMovementKind = kind
        scope.launch { pagerState.animateScrollToPage(1) }
    }

    // La barra è alta 60 dp + safe area e ha una sfumatura di 16 dp: il
    // contenuto e i FAB devono riservare lo spazio reale, navigazione di
    // sistema compresa, altrimenti il «+» finisce sotto la barra (BUG-042).
    val navigationInset =
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    CompositionLocalProvider(LocalBottomBarInset provides 72.dp + navigationInset) {
        Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Column(modifier = Modifier.fillMaxSize()) {
                TopAppBar(
                    title = {
                        val darkTheme =
                            MaterialTheme.colorScheme.background.luminance() < 0.5f
                        Image(
                            painter = painterResource(
                                if (darkTheme) {
                                    R.drawable.spendy_lockup_dark
                                } else {
                                    R.drawable.spendy_lockup_light
                                },
                            ),
                            contentDescription = "Spendy",
                            modifier = Modifier.height(26.dp),
                            contentScale = ContentScale.Fit,
                        )
                    },
                    actions = {
                        MainProfileMenu(
                            state = state,
                            onProfile = onProfile,
                            onSettings = onSettings,
                            onData = onData,
                            onTrash = onTrash,
                            onSearch = onSearch,
                            showGroups = state.mode == AppMode.SERVER,
                            onGroups = onGroups,
                            onLogout = onLogout,
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        beyondViewportPageCount = 1,
                    ) { page ->
                        when (page) {
                            0 -> DashboardContent(
                                state = state,
                                onRetry = viewModel::load,
                                onRetrySeries = viewModel::load,
                                onSelectPeriod = viewModel::setPeriod,
                                onOpenAccounts = onAccounts,
                                onOpenMovement = openNewMovement,
                                onOpenMovements = {
                                    scope.launch { pagerState.animateScrollToPage(1) }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                            1 -> MovementsScreen(
                                onBack = null,
                                showTopBar = false,
                                onCategories = onCategories,
                                pendingKind = pendingMovementKind,
                                onPendingKindConsumed = { pendingMovementKind = null },
                                active = pagerState.currentPage == 1,
                                modifier = Modifier.fillMaxSize(),
                            )
                            2 -> SavingsScreen(
                                showTopBar = false,
                                active = pagerState.currentPage == 2,
                                modifier = Modifier.fillMaxSize(),
                            )
                            3 -> InvestmentsScreen(
                                showTopBar = false,
                                active = pagerState.currentPage == 3,
                                modifier = Modifier.fillMaxSize(),
                            )
                            4 -> AutomationsScreen(
                                showTopBar = false,
                                active = pagerState.currentPage == 4,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }

            SpendyBottomBar(
                items = tabs,
                selectedIndex = pagerState.currentPage,
                onSelect = { index ->
                    scope.launch { pagerState.animateScrollToPage(index) }
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/**
 * Avatar in alto a destra con il menu rapido: testata con foto, nome, cognome
 * ed email, poi le voci che prima vivevano nella tab «Altro».
 */
@Composable
private fun MainProfileMenu(
    state: DashboardUiState,
    onProfile: () -> Unit,
    onSettings: () -> Unit,
    onData: () -> Unit,
    onTrash: () -> Unit,
    onSearch: () -> Unit,
    showGroups: Boolean,
    onGroups: () -> Unit,
    onLogout: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val fullName = listOf(state.firstName, state.lastName)
        .filter { it.isNotBlank() }
        .joinToString(" ")
        .ifBlank { state.displayName.ifBlank { state.email } }
    Box {
        IconButton(onClick = { open = true }) {
            ProfileAvatar(
                bitmap = state.avatar,
                initials = state.initials,
                size = 34.dp,
                contentDescription = stringResource(R.string.profile_avatar_description),
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.widthIn(min = 264.dp, max = 320.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProfileAvatar(
                    bitmap = state.avatar,
                    initials = state.initials,
                    size = 44.dp,
                    contentDescription = null,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = fullName.ifBlank { stringResource(R.string.app_name) },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.email.ifBlank {
                            stringResource(R.string.profile_no_email)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ProfileMenuEntry(R.drawable.ic_lucide_user, stringResource(R.string.profile_title)) {
                open = false
                onProfile()
            }
            ProfileMenuEntry(R.drawable.ic_lucide_settings, stringResource(R.string.settings_title)) {
                open = false
                onSettings()
            }
            ProfileMenuEntry(R.drawable.ic_lucide_arrow_left_right, stringResource(R.string.data_title)) {
                open = false
                onData()
            }
            ProfileMenuEntry(R.drawable.ic_lucide_trash_2, stringResource(R.string.trash_title)) {
                open = false
                onTrash()
            }
            ProfileMenuEntry(R.drawable.ic_lucide_search, stringResource(R.string.more_search)) {
                open = false
                onSearch()
            }
            if (showGroups) {
                ProfileMenuEntry(R.drawable.ic_lucide_users, "Gruppi (beta)") {
                    open = false
                    onGroups()
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
            ProfileMenuEntry(
                iconRes = R.drawable.ic_lucide_log_out,
                label = stringResource(R.string.profile_logout),
                tint = MaterialTheme.colorScheme.error,
            ) {
                open = false
                onLogout()
            }
        }
    }
}

@Composable
private fun ProfileMenuEntry(
    @DrawableRes iconRes: Int,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label, color = tint) },
        leadingIcon = {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = tint,
            )
        },
        onClick = onClick,
    )
}

@Composable
private fun DashboardContent(
    state: DashboardUiState,
    onRetry: () -> Unit,
    onRetrySeries: () -> Unit,
    onSelectPeriod: (DashboardPeriod) -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenMovement: (String) -> Unit,
    onOpenMovements: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        DashboardPeriodSelector(
            selected = state.period,
            onSelect = onSelectPeriod,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when {
                state.loading -> SpendyDashboardSkeleton(Modifier.fillMaxSize())
                state.error != null -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = state.error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                }
                state.data == null -> DashboardDataContent(
                    data = DashboardData(0, 0, 0, 0, 0),
                    series = null,
                    seriesError = state.seriesError,
                    onRetrySeries = onRetrySeries,
                    period = state.period,
                    onOpenAccounts = onOpenAccounts,
                    onOpenMovement = onOpenMovement,
                    onOpenMovements = onOpenMovements,
                )
                else -> DashboardDataContent(
                    data = state.data,
                    series = state.series,
                    seriesError = state.seriesError,
                    onRetrySeries = onRetrySeries,
                    period = state.period,
                    onOpenAccounts = onOpenAccounts,
                    onOpenMovement = onOpenMovement,
                    onOpenMovements = onOpenMovements,
                )
            }
        }
    }
}

/**
 * Selettore del periodo della dashboard: chip orizzontalmente scrollabili con i
 * preset del web (BUG-024). Le etichette sono in italiano, coerenti con l'app.
 */
@Composable
private fun DashboardPeriodSelector(
    selected: DashboardPeriod,
    onSelect: (DashboardPeriod) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DashboardPeriod.entries.forEach { period ->
            val isSelected = period == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(period) },
                label = {
                    Text(
                        text = period.label,
                        maxLines = 1,
                        softWrap = false,
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        }
    }
}

private fun DashboardData.isEffectivelyEmpty(): Boolean =
    totalBalanceCents == 0L &&
        totalPatrimonyCents == 0L &&
        savingsCents == 0L &&
        investmentsCostCents == 0L &&
        incomeCents == 0L &&
        expenseCents == 0L &&
        recentTransactions.isEmpty()

@Composable
private fun DashboardDataContent(
    data: DashboardData,
    series: SeriesData?,
    seriesError: String?,
    onRetrySeries: () -> Unit,
    period: DashboardPeriod,
    onOpenAccounts: () -> Unit,
    onOpenMovement: (String) -> Unit,
    onOpenMovements: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val empty = data.isEffectivelyEmpty()
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 28.dp + LocalBottomBarInset.current),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (empty) {
            EmptyDashboard(
                onOpenAccounts = onOpenAccounts,
                onAddMovement = { onOpenMovement("expense") },
            )
        } else {
            HeroBalanceCard(data = data, period = period, onOpenAccounts = onOpenAccounts)
            QuickActionsRow(
                onMovement = { onOpenMovement("expense") },
                onTransfer = { onOpenMovement("transfer") },
            )
            if (data.recentTransactions.isNotEmpty()) {
                RecentMovementsCard(
                    transactions = data.recentTransactions,
                    onOpenAll = onOpenMovements,
                )
            }
            DashboardSectionCard(title = stringResource(R.string.dashboard_charts_cashflow)) {
                InOutBars(incomeCents = data.incomeCents, expenseCents = data.expenseCents)
            }
            DashboardSectionCard(title = stringResource(R.string.dashboard_charts_balance)) {
                if (seriesError != null) {
                    ChartError(message = seriesError, onRetry = onRetrySeries)
                } else {
                    BalanceChart(series?.points.orEmpty())
                }
            }
            DashboardSectionCard(title = stringResource(R.string.dashboard_charts_categories)) {
                if (seriesError != null) {
                    ChartError(message = seriesError, onRetry = onRetrySeries)
                } else {
                    CategoryBars(series?.byCategory.orEmpty())
                }
            }
        }
    }
}

/** Card di sezione della Home: una card separata per ogni grafico (0.8.4). */
@Composable
private fun DashboardSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

/** Azioni rapide della Home: aprono il dialogo Movimenti col tipo già scelto. */
@Composable
private fun QuickActionsRow(
    onMovement: () -> Unit,
    onTransfer: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = onMovement, modifier = Modifier.weight(1f)) {
            Icon(
                painter = painterResource(R.drawable.ic_lucide_plus),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.size(6.dp))
            Text(stringResource(R.string.dashboard_action_movement))
        }
        OutlinedButton(onClick = onTransfer, modifier = Modifier.weight(1f)) {
            Icon(
                painter = painterResource(R.drawable.ic_lucide_arrow_left_right),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.size(6.dp))
            Text(
                text = stringResource(R.string.movement_transfer),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EmptyDashboard(
    onOpenAccounts: () -> Unit,
    onAddMovement: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_wallet),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = stringResource(R.string.dashboard_empty_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.dashboard_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(2.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = onOpenAccounts) {
                    Text(stringResource(R.string.dashboard_open_accounts))
                }
                TextButton(onClick = onAddMovement) {
                    Text(stringResource(R.string.dashboard_add_movement))
                }
            }
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Come funziona",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            StepRow("1", "Crea un conto", "Contanti, banca, carta: quello che usi ogni giorno.")
            StepRow("2", "Registra un movimento", "Spese, entrate e trasferimenti tra conti.")
            StepRow("3", "Guarda l'andamento", "Saldi, patrimonio e categorie si aggiornano da soli.")
        }
    }
}

@Composable
private fun StepRow(number: String, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                number,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HeroBalanceCard(
    data: DashboardData,
    period: DashboardPeriod,
    onOpenAccounts: () -> Unit,
) {
    val semantic = LocalSpendySemanticColors.current
    // Il server può restringere l'inizio (es. "Tutto" parte dalla prima
    // attività reale): si mostra l'intervallo effettivo, non quello richiesto.
    val (presetStart, presetEnd) = period.range()
    val startIso = data.periodStart.ifBlank { presetStart }
    val endIso = data.periodEnd.ifBlank { presetEnd }
    val periodNote = "${formatIsoDateItalian(startIso)} – ${formatIsoDateItalian(endIso)}" +
        stringResource(R.string.dashboard_period_flow_note)
    val investmentsNote = buildString {
        append(
            stringResource(
                R.string.dashboard_investments_value,
                formatCents(data.investmentsValueCents),
            ),
        )
        if (data.positionsWithoutPrice > 0) {
            append(" · ")
            append(
                pluralStringResource(
                    R.plurals.dashboard_positions_without_price,
                    data.positionsWithoutPrice,
                    data.positionsWithoutPrice,
                ),
            )
        }
    }
    val balanceColor = when {
        data.totalBalanceCents > 0L -> semantic.up
        data.totalBalanceCents < 0L -> semantic.down
        else -> MaterialTheme.colorScheme.onSurface
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            Color.Transparent,
                        ),
                    ),
                ),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 560.dp
                Column(modifier = Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.dashboard_period),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        // Portafoglio: i conti sono raggiungibili solo da qui (DC-114).
                        IconButton(onClick = onOpenAccounts) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lucide_wallet),
                                contentDescription = stringResource(R.string.dashboard_open_accounts),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Text(
                        text = formatCents(data.periodBalanceCents),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = periodNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    Spacer(Modifier.height(14.dp))
                    if (wide) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            DashboardMetric(
                                label = stringResource(R.string.dashboard_account_balance),
                                value = formatCents(data.totalBalanceCents),
                                valueColor = balanceColor,
                                modifier = Modifier.weight(1f),
                            )
                            DashboardMetric(
                                label = stringResource(R.string.dashboard_savings),
                                value = formatCents(data.savingsCents),
                                modifier = Modifier.weight(1f),
                            )
                            DashboardMetric(
                                label = stringResource(R.string.dashboard_investments),
                                value = formatCents(data.investmentsCostCents),
                                note = investmentsNote,
                                modifier = Modifier.weight(1f),
                            )
                            DashboardMetric(
                                label = stringResource(R.string.dashboard_patrimony),
                                value = formatCents(data.totalPatrimonyCents),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            DashboardMetric(
                                label = stringResource(R.string.dashboard_account_balance),
                                value = formatCents(data.totalBalanceCents),
                                valueColor = balanceColor,
                                modifier = Modifier.weight(1f),
                            )
                            DashboardMetric(
                                label = stringResource(R.string.dashboard_savings),
                                value = formatCents(data.savingsCents),
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            DashboardMetric(
                                label = stringResource(R.string.dashboard_investments),
                                value = formatCents(data.investmentsCostCents),
                                note = investmentsNote,
                                modifier = Modifier.weight(1f),
                            )
                            DashboardMetric(
                                label = stringResource(R.string.dashboard_patrimony),
                                value = formatCents(data.totalPatrimonyCents),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyChart(message: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_lucide_line_chart),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(26.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ChartError(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
        )
        TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
private fun BalanceChart(points: List<SeriesPoint>) {
    if (points.isEmpty() || points.all { it.saldoCents == 0L && it.patrimonioCents == 0L }) {
        EmptyChart(stringResource(R.string.chart_empty))
        return
    }
    val accent = MaterialTheme.colorScheme.primary
    val patrimonyColor = MaterialTheme.colorScheme.onSurfaceVariant
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
    var selected by remember(points) { mutableStateOf<Int?>(null) }
    val selectedPoint = selected?.let { points.getOrNull(it) }
    val selectedLabel = stringResource(
        R.string.chart_selected,
        formatIsoDateItalian(selectedPoint?.date.orEmpty()),
        formatCents(selectedPoint?.saldoCents ?: 0L),
        formatCents(selectedPoint?.patrimonioCents ?: 0L),
    )
    val firstPoint = points.first()
    val lastPoint = points.last()
    val chartDescription = "Grafico saldo e patrimonio, ${points.size} " +
        (if (points.size == 1) "punto" else "punti") +
        " dal ${formatIsoDateItalian(firstPoint.date)} al ${formatIsoDateItalian(lastPoint.date)}. " +
        "Ultimo saldo ${formatCents(lastPoint.saldoCents)}, " +
        "patrimonio ${formatCents(lastPoint.patrimonioCents)}."
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(170.dp)
            .semantics { contentDescription = chartDescription }
            .pointerInput(points) {
                detectTapGestures { offset ->
                    selected = nearestChartIndex(offset.x, size.width.toFloat(), points.size)
                }
            }
            .pointerInput(points) {
                detectHorizontalDragGestures { change, _ ->
                    selected = nearestChartIndex(
                        change.position.x,
                        size.width.toFloat(),
                        points.size,
                    )
                }
            },
    ) {
        val all = points.flatMap { listOf(it.saldoCents, it.patrimonioCents) }
        val min = minOf(0L, all.min())
        val max = maxOf(1L, all.max())
        val range = (max - min).coerceAtLeast(1L)
        fun x(index: Int): Float =
            if (points.size == 1) size.width / 2f else size.width * index / (points.size - 1)
        fun y(value: Long): Float =
            size.height - ((value - min).toFloat() / range.toFloat()) * size.height

        repeat(3) { index ->
            val gy = size.height * index / 2f
            drawLine(
                color = grid,
                start = androidx.compose.ui.geometry.Offset(0f, gy),
                end = androidx.compose.ui.geometry.Offset(size.width, gy),
                strokeWidth = 1f,
            )
        }

        val balancePath = Path()
        points.forEachIndexed { index, point ->
            if (index == 0) balancePath.moveTo(x(0), y(point.saldoCents))
            else balancePath.lineTo(x(index), y(point.saldoCents))
        }
        if (points.size > 1) {
            val fillPath = Path().apply {
                addPath(balancePath)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(accent.copy(alpha = 0.30f), Color.Transparent),
                ),
            )
        }
        drawPath(
            path = balancePath,
            color = accent,
            style = Stroke(
                width = 2.6.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )

        val patrimonyPath = Path()
        points.forEachIndexed { index, point ->
            if (index == 0) patrimonyPath.moveTo(x(0), y(point.patrimonioCents))
            else patrimonyPath.lineTo(x(index), y(point.patrimonioCents))
        }
        drawPath(
            path = patrimonyPath,
            color = patrimonyColor.copy(alpha = 0.9f),
            style = Stroke(
                width = 1.8.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
            ),
        )

        val last = points.last()
        drawCircle(
            color = accent,
            radius = 4.dp.toPx(),
            center = androidx.compose.ui.geometry.Offset(
                x(points.lastIndex),
                y(last.saldoCents),
            ),
        )

        selected?.let { index ->
            val point = points.getOrNull(index) ?: return@let
            val guideX = x(index)
            drawLine(
                color = accent.copy(alpha = 0.55f),
                start = androidx.compose.ui.geometry.Offset(guideX, 0f),
                end = androidx.compose.ui.geometry.Offset(guideX, size.height),
                strokeWidth = 1.dp.toPx(),
            )
            drawCircle(
                color = accent,
                radius = 4.5.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(
                    guideX,
                    y(point.saldoCents),
                ),
            )
            drawCircle(
                color = patrimonyColor,
                radius = 3.5.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(
                    guideX,
                    y(point.patrimonioCents),
                ),
            )
        }
    }
    Spacer(Modifier.height(6.dp))
    Text(
        text = if (selectedPoint == null) {
            stringResource(R.string.chart_hint)
        } else {
            selectedLabel
        },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LegendDot(color = accent, label = "Saldo")
        LegendDot(color = patrimonyColor, label = "Patrimonio")
    }
}

private fun nearestChartIndex(x: Float, width: Float, count: Int): Int {
    if (width <= 0f || count <= 1) return 0
    return ((x / width) * (count - 1)).roundToInt().coerceIn(0, count - 1)
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.size(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
