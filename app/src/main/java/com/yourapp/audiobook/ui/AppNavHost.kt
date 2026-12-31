package com.yourapp.audiobook.ui
import android.app.Activity
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.yourapp.audiobook.AudioBookApplication

import com.yourapp.audiobook.data.SettingsStore
import com.yourapp.audiobook.ui.components.AnixartBottomTabBar
import com.yourapp.audiobook.ui.components.AnixartMotion
import com.yourapp.audiobook.ui.components.AnixartTabColors
import com.yourapp.audiobook.ui.components.AnixartTab
import com.yourapp.audiobook.ui.components.LocalNavController
import com.yourapp.audiobook.ui.components.MiniPlayer
import com.yourapp.audiobook.ui.config.LocalUiConfig
import com.yourapp.audiobook.ui.config.NavSection
import com.yourapp.audiobook.ui.config.navSectionIcon
import com.yourapp.audiobook.ui.config.navSectionLabel
import com.yourapp.audiobook.ui.seasonal.LocalSeasonalClock
import com.yourapp.audiobook.ui.seasonal.SeasonalBarDecoration
import com.yourapp.audiobook.ui.seasonal.SeasonalNavIcon
import com.yourapp.audiobook.ui.seasonal.SeasonalOverlay
import com.yourapp.audiobook.ui.seasonal.SeasonalTheme
import com.yourapp.audiobook.ui.seasonal.rememberSeasonalClock
import com.yourapp.audiobook.ui.seasonal.rememberSeasonalTheme

private data class TabItem(
    val section: NavSection,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
)

/** Разделы навигации: иконка. Порядок, видимость и подписи — из настроек. */
private val tabs: List<TabItem> = NavSection.entries.map {
    TabItem(it, navSectionIcon(it))
}

/** Пересобирает список вкладок по разделам, сохраняя иконки. */
private fun List<TabItem>.forSections(sections: List<NavSection>): List<TabItem> {
    val bySection = associate { it.section to it }
    return sections.mapNotNull { bySection[it] }
}

/** Переход между вкладками: 650 мс, сдвиг на всю ширину, линейная кривая. */
private fun AnimatedContentTransitionScope<*>.anixartTabEnter(direction: Int): EnterTransition {
    val slideSpec = tween<IntOffset>(
        durationMillis = AnixartMotion.SCREEN_DURATION_MS,
        easing = AnixartMotion.ScreenEasing,
    )
    return when {
        direction > 0 -> slideInHorizontally(animationSpec = slideSpec, initialOffsetX = { it })
        direction < 0 -> slideInHorizontally(animationSpec = slideSpec, initialOffsetX = { -it })
        else -> EnterTransition.None
    }
}

private fun AnimatedContentTransitionScope<*>.anixartTabExit(direction: Int): ExitTransition {
    val slideSpec = tween<IntOffset>(
        durationMillis = AnixartMotion.SCREEN_DURATION_MS,
        easing = AnixartMotion.ScreenEasing,
    )
    return when {
        direction > 0 -> slideOutHorizontally(animationSpec = slideSpec, targetOffsetX = { -it })
        direction < 0 -> slideOutHorizontally(animationSpec = slideSpec, targetOffsetX = { it })
        else -> ExitTransition.None
    }
}

/**
 * Открытие/закрытие обычного экрана по образцу screen_open_enter/exit из Anixart:
 * 120 мс сдвиг на 7% ширины (fast_out_slow_in) + короткий fade.
 */
private fun AnimatedContentTransitionScope<*>.anixartOpenEnter(forward: Boolean): EnterTransition {
    val slideSpec = tween<IntOffset>(
        durationMillis = AnixartMotion.SCREEN_OPEN_DURATION_MS,
        easing = AnixartMotion.FastOutSlowIn,
    )
    val fadeSpec = tween<Float>(
        durationMillis = AnixartMotion.SCREEN_OPEN_FADE_IN_MS,
        delayMillis = AnixartMotion.SCREEN_OPEN_FADE_DELAY_MS,
        easing = LinearEasing,
    )
    return if (forward) {
        slideInHorizontally(animationSpec = slideSpec, initialOffsetX = { (it * 0.07f).toInt() }) +
            fadeIn(fadeSpec)
    } else {
        slideInHorizontally(animationSpec = slideSpec, initialOffsetX = { -(it * 0.07f).toInt() }) +
            fadeIn(fadeSpec)
    }
}

private fun AnimatedContentTransitionScope<*>.anixartOpenExit(forward: Boolean): ExitTransition {
    val slideSpec = tween<IntOffset>(
        durationMillis = AnixartMotion.SCREEN_OPEN_DURATION_MS,
        easing = AnixartMotion.FastOutSlowIn,
    )
    val fadeSpec = tween<Float>(
        durationMillis = AnixartMotion.SCREEN_OPEN_FADE_OUT_MS,
        easing = LinearEasing,
    )
    return if (forward) {
        slideOutHorizontally(animationSpec = slideSpec, targetOffsetX = { -(it * 0.07f).toInt() }) +
            fadeOut(fadeSpec)
    } else {
        slideOutHorizontally(animationSpec = slideSpec, targetOffsetX = { (it * 0.07f).toInt() }) +
            fadeOut(fadeSpec)
    }
}

/**
 * Направление перехода по порядку вкладок: 1 — вправо, -1 — влево.
 * Экраны вне нижней панели (книга, плеер, настройки) считаются «вперёд».
 */
private fun navTransitionDirection(
    fromRoute: String?,
    toRoute: String?,
    tabOrder: List<String>,
): Int {
    val from = fromRoute?.let(tabOrder::indexOf) ?: -1
    val to = toRoute?.let(tabOrder::indexOf) ?: -1
    return if (from >= 0 && to >= 0) (to - from).coerceIn(-1, 1) else 1
}

@Composable
fun AppNavHost(onExitApp: () -> Unit) {
    val app = LocalContext.current.applicationContext as AudioBookApplication
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val nowPlaying by app.playerController.nowPlaying.collectAsStateWithLifecycle()
    val nextBookSuggestion by app.playerController.nextBookSuggestion.collectAsStateWithLifecycle()
    val closeOnBackLongPress by app.settingsStore.closeOnBackLongPress.collectAsStateWithLifecycle(initialValue = false)
    val openPlayerOnLaunch by app.settingsStore.openPlayerOnLaunch.collectAsStateWithLifecycle(initialValue = false)
    val bookOpenEffect by app.settingsStore.bookOpenEffect.collectAsStateWithLifecycle(initialValue = true)
    val themeMode by app.settingsStore.themeMode.collectAsStateWithLifecycle(initialValue = SettingsStore.THEME_SYSTEM)
    val halloweenForcedDark = rememberSeasonalTheme() == SeasonalTheme.HALLOWEEN
    val canDownload = downloadsAvailable
    // Тёмная тема: текст навигации белый; светлая — чёрный (onSurface).
    val darkTheme = if (halloweenForcedDark) {
        true
    } else {
        when (themeMode) {
            SettingsStore.THEME_DARK -> true
            SettingsStore.THEME_LIGHT -> false
            else -> isSystemInDarkTheme()
        }
    }
    val navTextColor = if (darkTheme) Color.White else MaterialTheme.colorScheme.onSurface
    val navUnselectedColor =
        if (darkTheme) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
    var playerOpenedOnLaunch by remember { mutableStateOf(false) }
    // Порядок и состав нижней навигации берём из настроек, поэтому вкладки
    // строятся заново при каждом изменении. Подписи берём из ресурсов, чтобы
    // язык экрана и язык настроек совпадали.
    val uiConfig = LocalUiConfig.current
    // visibleSections уже умеет подставлять HOME, если скрыты все разделы
    // (например, после восстановления из старой резервной копии), поэтому
    // нижняя панель не может оказаться пустой. Разделы только для ТВ в неё
    // не попадают: на смартфоне «Избранное» и «Буду слушать» живут в «Я».
    val visibleTabs = remember(uiConfig.visibleSections) {
        tabs.forSections(uiConfig.visibleSections)
    }
    // Боковая панель TV: все разделы в порядке объявления, без настроек —
    // на ТВ их и скрывать нечем.
    val tvTabs = remember { tabs.forSections(NavSection.TV) }
    val tabRoutes = remember(visibleTabs) { visibleTabs.map { it.section.route } }
    val navRoutes = remember(visibleTabs, tvTabs) { (visibleTabs + tvTabs).map { it.section.route } }
    // Стартовый раздел запоминается один раз: пересоздавать граф навигации во
    // время работы приложения нельзя, поэтому смена раздела применяется при
    // следующем запуске. AppRoot дожидается первого значения из DataStore,
    // так что здесь уже не значение по умолчанию, а сохранённое.
    val startRoute = remember(canDownload) {
        val section = uiConfig.effectiveStartSection
        // На ТВ раздела «Загрузки» нет, поэтому сохранённый стартовый выбор
        // с телефона не должен открывать недоступный экран.
        if (!canDownload && section == NavSection.DOWNLOADS) {
            NavSection.HOME.route
        } else {
            section.route
        }
    }
    // Нижний системный отступ (жестовая зона/системная панель): как в Anixart,
    // он добавляется к внешнему отступу пилюли (16.dp), а не к её высоте.
    val navBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val anixartTabs = visibleTabs.map {
        AnixartTab(it.section.route, it.icon, navSectionLabel(it.section))
    }
    // Цвета вкладок. Подложка, обводка индикатора и тень — значения Anixart
    // (bottom_nav_background / bottom_nav_indicator_active / shadow_*),
    // цвета иконок и текста остаются из темы приложения.
    val tabColors = AnixartTabColors(
        surface = if (darkTheme) Color(0xFF252525) else Color(0xFFFFFFFF),
        indicator = if (darkTheme) Color(0xFF494458) else Color(0xFFD2D8E8),
        activeText = navTextColor,
        inactiveText = navUnselectedColor,
        ambientShadow = if (darkTheme) Color(0x13000000) else Color(0x0D000000),
        keyShadow = if (darkTheme) Color(0x54000000) else Color(0x38000000),
    )

    // Плеер открываем независимо от того, успела ли загрузиться последняя
    // книга: иначе на чистой установке без истории настройка не срабатывала бы.
    LaunchedEffect(openPlayerOnLaunch, playerOpenedOnLaunch) {
        if (openPlayerOnLaunch && !playerOpenedOnLaunch) {
            navController.navigate("player") { launchSingleTop = true }
            playerOpenedOnLaunch = true
        }
    }

    // Когда книга закончилась и есть следующая в серии — открываем плеер,
    // чтобы пользователь увидел предложение воспроизвести её.
    LaunchedEffect(nextBookSuggestion, currentRoute) {
        if (nextBookSuggestion != null && currentRoute != "player") {
            navController.navigate("player") { launchSingleTop = true }
        }
    }

    BackHandler(enabled = closeOnBackLongPress && currentRoute in navRoutes) {
        onExitApp()
    }

    val tvMode = isTvMode

    // На Android TV после «Слушать» сразу открывается плеер: оставаться на
    // странице книги незачем, а вернуться с неё с пульта неудобно.
    // Реагируем именно на запуск воспроизведения, а не на смену книги —
    // иначе повторное «Слушать» для уже загруженной книги ничего бы не делало.
    val playStarts by app.playerController.playStarts.collectAsStateWithLifecycle()
    LaunchedEffect(tvMode, playStarts) {
        if (tvMode && playStarts > 0 && currentRoute != "player") {
            navController.navigate("player") { launchSingleTop = true }
        }
    }

    val showMini = nowPlaying != null && currentRoute != "player"
    val showNav = !tvMode && currentRoute in tabRoutes
    val isLibrary = currentRoute == "library"
    val seasonalClock = rememberSeasonalClock()



    CompositionLocalProvider(
        LocalNavController provides navController,
        LocalMiniPlayerVisible provides showMini,
        LocalSeasonalClock provides seasonalClock,
    ) {
    if (tvMode) {
        Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .statusBarsPadding(),
        ) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (currentRoute != "player") {
                    TvSideNav(
                        tabs = tvTabs,
                        currentRoute = currentRoute,
                        hideLabels = false,
                        textColor = navTextColor,
                        unselectedColor = navUnselectedColor,
                        onTabSelected = { route ->
                            navController.navigate(route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                }
                NavHost(
                    navController = navController,
                    startDestination = startRoute,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) {
                    appRoutes(navController, canDownload)
                }
            }
            if (showMini) {
                val mini = nowPlaying
                if (mini != null) {
                    Box(Modifier.navigationBarsPadding()) {
                        MiniPlayer(
                            nowPlaying = mini,
                            player = app.playerController.player,
                            onClick = { navController.navigate("player") },
                            onToggle = { app.playerController.togglePlayPause() },
                        )
                    }
                }
            }
        }
        SeasonalOverlay(Modifier.fillMaxSize())
        Box(Modifier.align(Alignment.TopCenter).statusBarsPadding()) {
            SeasonalBarDecoration()
        }
        }
    } else {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            NavHost(
                navController = navController,
                startDestination = startRoute,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isLibrary) Modifier else Modifier.statusBarsPadding()),
                enterTransition = {
                    val from = initialState.destination.route
                    val to = targetState.destination.route
                    if (bookOpenEffect && to?.startsWith("book/") == true) {
                        fadeIn(
                            tween(
                                durationMillis = 300,
                                delayMillis = 60,
                                easing = LinearEasing,
                            ),
                        ) + scaleIn(
                            animationSpec = tween(
                                durationMillis = 420,
                                easing = AnixartMotion.FastOutSlowIn,
                            ),
                            initialScale = 0.94f,
                        )
                    } else if (from in tabRoutes && to in tabRoutes) {
                        anixartTabEnter(navTransitionDirection(from, to, tabRoutes))
                    } else {
                        anixartOpenEnter(forward = true)
                    }
                },
                exitTransition = {
                    val from = initialState.destination.route
                    val to = targetState.destination.route
                    if (bookOpenEffect && to?.startsWith("book/") == true) {
                        fadeOut(tween(durationMillis = 240)) + scaleOut(
                            animationSpec = tween(
                                durationMillis = 320,
                                easing = AnixartMotion.FastOutSlowIn,
                            ),
                            targetScale = 0.97f,
                        )
                    } else if (from in tabRoutes && to in tabRoutes) {
                        anixartTabExit(navTransitionDirection(from, to, tabRoutes))
                    } else {
                        anixartOpenExit(forward = true)
                    }
                },
                popEnterTransition = {
                    val from = initialState.destination.route
                    val to = targetState.destination.route
                    if (bookOpenEffect && from?.startsWith("book/") == true) {
                        fadeIn(tween(durationMillis = 260)) + scaleIn(
                            animationSpec = tween(
                                durationMillis = 360,
                                easing = AnixartMotion.FastOutSlowIn,
                            ),
                            initialScale = 0.98f,
                        )
                    } else if (from in tabRoutes && to in tabRoutes) {
                        anixartTabEnter(navTransitionDirection(from, to, tabRoutes))
                    } else {
                        anixartOpenEnter(forward = false)
                    }
                },
                popExitTransition = {
                    val from = initialState.destination.route
                    val to = targetState.destination.route
                    if (bookOpenEffect && from?.startsWith("book/") == true) {
                        fadeOut(tween(durationMillis = 220)) + scaleOut(
                            animationSpec = tween(
                                durationMillis = 300,
                                easing = AnixartMotion.FastOutSlowIn,
                            ),
                            targetScale = 0.97f,
                        )
                    } else if (from in tabRoutes && to in tabRoutes) {
                        anixartTabExit(navTransitionDirection(from, to, tabRoutes))
                    } else {
                        anixartOpenExit(forward = false)
                    }
                },
            ) {
                appRoutes(navController, canDownload)
            }
            SeasonalOverlay(Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.TopCenter).statusBarsPadding()) {
                SeasonalBarDecoration()
            }
            if (showMini || showNav) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                ) {
                    if (showNav) {
                        // Панель вкладок в стиле Anixart: пилюля 56.dp по центру
                        // с 8.dp вертикальных отступов (без лишнего зазора снизу).
                        // Когда мини-плеер показан, системный inset добавляется
                        // к нему, а не к панели вкладок.
                        AnixartBottomTabBar(
                            tabs = anixartTabs,
                            selectedRoute = currentRoute,
                            hideLabels = false,
                            colors = tabColors,
                            bottomInset = if (showMini) 0.dp else navBarInset,
                            onTabSelected = { route ->
                                if (route == currentRoute) return@AnixartBottomTabBar
                                if (route == startRoute) {
                                    // Стартовый маршрут уже лежит внизу стека. Обычный
                                    // navigate() с launchSingleTop не создаёт новый entry,
                                    // поэтому AnimatedContent не видит смены экрана.
                                    // popBackStack даёт настоящий pop-переход со сдвигом.
                                    navController.popBackStack(startRoute, inclusive = false)
                                } else {
                                    navController.navigate(route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                        )
                    }
                    // Мини-плеер внизу, под вкладками навигации: белая подложка
                    // без скругления углов.
                    if (showMini) {
                        val mini = nowPlaying
                        if (mini != null) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding(),
                            ) {
                                MiniPlayer(
                                    nowPlaying = mini,
                                    player = app.playerController.player,
                                    onClick = { navController.navigate("player") },
                                    onToggle = { app.playerController.togglePlayPause() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/**
 * Боковая панель навигации (закладки слева) для режима Android TV.
 */
@Composable
private fun TvSideNav(
    tabs: List<TabItem>,
    currentRoute: String?,
    hideLabels: Boolean,
    textColor: Color,
    unselectedColor: Color,
    onTabSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(112.dp)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Одинаковые отступы сверху и снизу: блок пунктов по центру экрана.
        Spacer(Modifier.weight(1f))
        tabs.forEachIndexed { index, tab ->
            if (index > 0) Spacer(Modifier.height(4.dp))
            val route = tab.section.route
            val label = navSectionLabel(tab.section)
            NavigationRailItem(
                selected = currentRoute == route,
                onClick = { onTabSelected(route) },
                icon = {
                    SeasonalNavIcon(
                        icon = tab.icon,
                        label = label,
                        route = route,
                        tint = if (currentRoute == route) textColor else unselectedColor,
                        modifier = Modifier.size(24.dp),
                    )
                },
                label = if (hideLabels) null else {
                    { Text(label, style = MaterialTheme.typography.labelSmall) }
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = textColor,
                    selectedTextColor = textColor,
                    indicatorColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = unselectedColor,
                    unselectedTextColor = unselectedColor,
                ),
                modifier = Modifier.tvFocus().height(52.dp),
            )
        }
        Spacer(Modifier.weight(1f))
    }
}

private fun NavGraphBuilder.appRoutes(navController: NavHostController, canDownload: Boolean) {
    composable("home") {
        HomeScreen(navController)
    }
    composable("new") {
        NewBooksScreen(navController)
    }
    composable(
        route = "search?q={q}",
        arguments = listOf(
            navArgument("q") {
                type = NavType.StringType
                defaultValue = ""
            },
        ),
    ) { entry ->
        SearchScreen(
            navController = navController,
            initialQuery = entry.arguments?.getString("q").orEmpty(),
        )
    }
    composable("genres") {
        GenresScreen(navController)
    }
    composable("history") {
        HistoryScreen(navController)
    }
    composable("me") {
        ProfileScreen(navController)
    }
    composable("favorites") {
        FavoritesScreen(navController)
    }
    composable("donate") {
        DonateScreen(navController)
    }
    composable("watchlist") {
        WatchlistScreen(navController)
    }
    composable("library") {
        if (isTvMode) {
            LaunchedEffect(Unit) { navController.popBackStack() }
        } else {
            LibraryScreen(navController)
        }
    }
    composable(
        route = "genre/{url}?name={name}",
        arguments = listOf(
            navArgument("url") { type = NavType.StringType },
            navArgument("name") {
                type = NavType.StringType
                defaultValue = ""
            },
        ),
    ) { entry ->
        val url = entry.arguments?.getString("url") ?: return@composable
        val name = entry.arguments?.getString("name").orEmpty()
        GenreBooksScreen(genreUrl = url, genreName = name, navController = navController)
    }
    composable(
        route = "series/{bookKey}?url={url}&title={title}",
        arguments = listOf(
            navArgument("bookKey") { type = NavType.StringType },
            navArgument("url") {
                type = NavType.StringType
                defaultValue = ""
            },
            navArgument("title") {
                type = NavType.StringType
                defaultValue = ""
            },
        ),
    ) { entry ->
        val bookKey = entry.arguments?.getString("bookKey") ?: return@composable
        val seriesUrl = entry.arguments?.getString("url").orEmpty()
        val title = entry.arguments?.getString("title").orEmpty()
        val sourceId = bookKey.substringBefore(":")
        SeriesBooksScreen(
            sourceId = sourceId,
            seriesUrl = seriesUrl,
            seriesTitle = title,
            navController = navController,
        )
    }
    composable("source") {
        SourceScreen(navController)
    }
    composable(
        route = "person/{name}?mode={mode}",
        arguments = listOf(
            navArgument("name") { type = NavType.StringType },
            navArgument("mode") {
                type = NavType.StringType
                defaultValue = "author"
            },
        ),
    ) { entry ->
        val name = entry.arguments?.getString("name") ?: return@composable
        val mode = entry.arguments?.getString("mode") ?: "author"
        PersonBooksScreen(personName = name, mode = mode, navController = navController)
    }
    composable("settings") {
        SettingsScreen(navController)
    }
    composable("downloads") {
        if (canDownload) {
            DownloadsScreen(navController)
        } else {
            // Экран может остаться в back stack после переключения в ТВ-режим.
            LaunchedEffect(Unit) {
                navController.navigate(NavSection.HOME.route) {
                    popUpTo("downloads") { inclusive = true }
                }
            }
        }
    }
    composable(
        route = "book/{key}",
        arguments = listOf(navArgument("key") { type = NavType.StringType }),
    ) { entry ->
        val key = entry.arguments?.getString("key") ?: return@composable
        BookScreen(bookKey = key, navController = navController)
    }
    composable(
        route = "similar/{bookKey}",
        arguments = listOf(navArgument("bookKey") { type = NavType.StringType }),
    ) { entry ->
        val bookKey = entry.arguments?.getString("bookKey") ?: return@composable
        SimilarBooksScreen(bookKey = bookKey, navController = navController)
    }
    composable("player") {
        PlayerScreen(navController)
    }
}