import java.io.File

private fun stripKotlinComments(source: String): String {
    val out = StringBuilder(source.length)
    var i = 0
    val n = source.length
    var inLineComment = false
    var inBlockComment = false
    var inTripleQuote = false
    var inString = false
    var inChar = false
    while (i < n) {
        val c = source[i]
        val next = if (i + 1 < n) source[i + 1] else '\u0000'
        when {
            inLineComment -> {
                if (c == '\n') {
                    inLineComment = false
                    out.append('\n')
                }
            }
            inBlockComment -> {
                if (c == '*' && next == '/') {
                    inBlockComment = false
                    i++
                } else if (c == '\n') {
                    out.append('\n')
                }
            }
            inTripleQuote -> {
                out.append(c)
                if (c == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"') {
                    out.append("\"\"")
                    i += 2
                    inTripleQuote = false
                }
            }
            inString -> {
                out.append(c)
                if (c == '\\' && i + 1 < n) {
                    out.append(next)
                    i++
                } else if (c == '"') {
                    inString = false
                }
            }
            inChar -> {
                out.append(c)
                if (c == '\\' && i + 1 < n) {
                    out.append(next)
                    i++
                } else if (c == '\'') {
                    inChar = false
                }
            }
            c == '/' && next == '/' -> {
                inLineComment = true
                i++
            }
            c == '/' && next == '*' -> {
                inBlockComment = true
                i++
            }
            c == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"' -> {
                out.append("\"\"\"")
                i += 2
                inTripleQuote = true
            }
            c == '"' -> {
                inString = true
                out.append(c)
            }
            c == '\'' -> {
                inChar = true
                out.append(c)
            }
            else -> out.append(c)
        }
        i++
    }
    return out.toString()
}

private fun callArgumentBlock(source: String, startIndex: Int): String {
    var depth = 0
    var i = startIndex
    while (i < source.length) {
        when (source[i]) {
            '(' -> depth++
            ')' -> {
                depth--
                if (depth == 0) return source.substring(startIndex, i + 1)
            }
        }
        i++
    }
    return source.substring(startIndex)
}

private fun lineOf(source: String, index: Int): Int {
    var line = 1
    for (i in 0 until index.coerceAtMost(source.length)) {
        if (source[i] == '\n') line++
    }
    return line
}

val sourceRootDir: File = layout.projectDirectory.dir("src/main/java/com/github/gbandszxc/yuuka").asFile

tasks.register("lintMotionDesign") {
    group = "verification"
    description = "Enforces Yuuka motion, anchored sheet, and unified route navigation contracts (DESIGN.md §3)."
    inputs.dir(sourceRootDir)

    doLast {
        val violations = mutableListOf<String>()
        fun fail(rule: String, file: File, line: Int? = null, message: String) {
            val rel = file.relativeTo(sourceRootDir).path.replace('\\', '/')
            val loc = if (line != null) "$rel:$line" else rel
            violations += "[$rule] $loc — $message (see DESIGN.md §3)"
        }

        val screensDir = File(sourceRootDir, "ui/screens")
        val screenFiles = screensDir.listFiles { f -> f.isFile && f.extension == "kt" }.orEmpty().sortedBy { it.name }
        val screenFnRegex = Regex("""@Composable\s+(?:internal\s+|private\s+|public\s+)?fun\s+([A-Z]\w*Screen)\s*\(""")
        val backHandlerRegex = Regex("""\bBackHandler\s*\(""")
        val predictiveBackRegex = Regex("""\bPredictiveBackHandler\b""")

        for (file in screenFiles) {
            val clean = stripKotlinComments(file.readText())
            for (match in predictiveBackRegex.findAll(clean)) {
                fail(
                    "MOTION-001",
                    file,
                    lineOf(clean, match.range.first),
                    "PredictiveBackHandler is forbidden inside ui/screens/; route predictive back through RouteNavigator",
                )
            }
            for (match in backHandlerRegex.findAll(clean)) {
                val args = callArgumentBlock(clean, match.range.last)
                if (!Regex("""\benabled\s*=""").containsMatchIn(args)) {
                    fail(
                        "MOTION-002",
                        file,
                        lineOf(clean, match.range.first),
                        "BackHandler inside ui/screens/ must pass an explicit enabled = ... gated by isInteractiveTop",
                    )
                }
            }
            for (match in screenFnRegex.findAll(clean)) {
                val name = match.groupValues[1]
                if (!clean.contains("yuukaCanvasBackdrop()")) {
                    fail("MOTION-004", file, lineOf(clean, match.range.first), "$name must apply yuukaCanvasBackdrop()")
                }
                if (!clean.contains("GlassTopBar(")) {
                    fail("MOTION-004", file, lineOf(clean, match.range.first), "$name must render GlassTopBar(...)")
                }
            }
        }

        val appRoutesFile = File(sourceRootDir, "ui/AppRoutes.kt")
        val mainActivityFile = File(sourceRootDir, "MainActivity.kt")
        if (!appRoutesFile.isFile || !mainActivityFile.isFile) {
            fail("MOTION-003", mainActivityFile, message = "Missing ui/AppRoutes.kt or MainActivity.kt")
        } else {
            val routesClean = stripKotlinComments(appRoutesFile.readText())
            val mainClean = stripKotlinComments(mainActivityFile.readText())
            if (!mainClean.contains("rememberRouteNavigator(")) {
                fail("MOTION-003", mainActivityFile, message = "MainActivity must instantiate RouteNavigator via rememberRouteNavigator")
            }
            if (!mainClean.contains("RouteLayerHost(")) {
                fail("MOTION-003", mainActivityFile, message = "MainActivity must render top-level routes via RouteLayerHost")
            }
            val animatedContentMatch = Regex("""\bAnimatedContent\b""").find(mainClean)
            if (animatedContentMatch != null) {
                fail(
                    "MOTION-003",
                    mainActivityFile,
                    lineOf(mainClean, animatedContentMatch.range.first),
                    "Top-level routes must not use AnimatedContent",
                )
            }
            if (mainClean.contains("initialState == AppRoute.ProfileSync") ||
                mainClean.contains("currentRoute != AppRoute.ProfileSync")
            ) {
                fail("MOTION-003", mainActivityFile, message = "ProfileSync-specific transition bypasses are forbidden")
            }

            val appRouteSection = routesClean.substringAfter("sealed interface AppRoute", "")
                .substringBefore("\n}")
            val routeNames = Regex("""data\s+(?:object|class)\s+(\w+)""")
                .findAll(appRouteSection)
                .map { it.groupValues[1] }
                .toList()
            for (routeName in routeNames) {
                if (!Regex("""\bAppRoute\.$routeName\b""").containsMatchIn(mainClean)) {
                    fail(
                        "MOTION-003",
                        mainActivityFile,
                        message = "AppRoute.$routeName declared in AppRoutes.kt is not handled in MainActivity.kt",
                    )
                }
            }

            val workspaceOpenRoute = Regex("""onOpenRoute\s*=\s*\{[^}]*\}""").find(mainClean)
            if (workspaceOpenRoute == null || !workspaceOpenRoute.value.contains("RouteTransitionStyle.Menu")) {
                fail(
                    "MOTION-003",
                    mainActivityFile,
                    workspaceOpenRoute?.let { lineOf(mainClean, it.range.first) },
                    "BrowserWorkspaceActions onOpenRoute must push with RouteTransitionStyle.Menu",
                )
            }
            for (screenCall in listOf("SettingsHubScreen(", "SettingsCategoryScreen(")) {
                val start = mainClean.indexOf(screenCall)
                if (start < 0) {
                    fail("MOTION-003", mainActivityFile, message = "Expected $screenCall call in MainActivity.kt")
                } else {
                    val callBlock = callArgumentBlock(mainClean, mainClean.indexOf('(', start))
                    val settingsRouteMatch = Regex("""onOpenRoute\s*=\s*\{[^}]*\}""").find(callBlock)
                    if (settingsRouteMatch == null || !settingsRouteMatch.value.contains("RouteTransitionStyle.Settings")) {
                        fail(
                            "MOTION-003",
                            mainActivityFile,
                            lineOf(mainClean, start),
                            "$screenCall onOpenRoute must push with RouteTransitionStyle.Settings",
                        )
                    }
                }
            }
        }

        val glassControlsFile = File(sourceRootDir, "ui/components/GlassControls.kt")
        val glassClean = stripKotlinComments(glassControlsFile.readText())
        val sheetStart = glassClean.indexOf("fun GlassAnchoredSheet(")
        val sheetEnd = glassClean.indexOf("fun GlassToastPill(", startIndex = sheetStart.coerceAtLeast(0))
        if (sheetStart < 0 || sheetEnd <= sheetStart) {
            fail("MOTION-005", glassControlsFile, message = "Could not locate GlassAnchoredSheet body")
        } else {
            val sheetBody = glassClean.substring(sheetStart, sheetEnd)
            if (sheetBody.contains("AnimatedVisibility")) {
                fail(
                    "MOTION-005",
                    glassControlsFile,
                    lineOf(glassClean, sheetStart),
                    "GlassAnchoredSheet must not use AnimatedVisibility to decouple fade/scale",
                )
            }
            if (Regex("""clickable\s*\(\s*enabled\s*=""").containsMatchIn(sheetBody)) {
                fail(
                    "MOTION-005",
                    glassControlsFile,
                    lineOf(glassClean, sheetStart),
                    "GlassAnchoredSheet must omit clickable when hidden instead of passing enabled = false",
                )
            }
            if (!sheetBody.contains("rememberGraphicsLayer(") || !sheetBody.contains("drawLayer(")) {
                fail(
                    "MOTION-005",
                    glassControlsFile,
                    lineOf(glassClean, sheetStart),
                    "GlassAnchoredSheet must snapshot via rememberGraphicsLayer() and drawLayer()",
                )
            }
            val toastBody = glassClean.substring(sheetEnd)
            if (toastBody.contains("AnimatedVisibility")) {
                fail(
                    "MOTION-005",
                    glassControlsFile,
                    lineOf(glassClean, sheetEnd),
                    "GlassToastPill must use GlassAnchoredReveal instead of AnimatedVisibility",
                )
            }
        }

        val menuSheetFile = File(sourceRootDir, "ui/browser/BrowserMenuSheet.kt")
        val menuClean = stripKotlinComments(menuSheetFile.readText())
        val delayMatch = Regex("""\bdelay\s*\(""").find(menuClean)
        if (delayMatch != null) {
            fail(
                "MOTION-005",
                menuSheetFile,
                lineOf(menuClean, delayMatch.range.first),
                "BrowserMenuSheet must not use delay(...) close timers",
            )
        }
        val menuAnchoredStart = menuClean.indexOf("GlassAnchoredSheet(")
        if (menuAnchoredStart < 0) {
            fail("MOTION-005", menuSheetFile, message = "BrowserMenuSheet must render using GlassAnchoredSheet")
        } else {
            val callBlock = callArgumentBlock(menuClean, menuClean.indexOf('(', menuAnchoredStart))
            if (!Regex("""\bprogress\s*=""").containsMatchIn(callBlock)) {
                fail(
                    "MOTION-005",
                    menuSheetFile,
                    lineOf(menuClean, menuAnchoredStart),
                    "BrowserMenuSheet must pass a caller-owned progress = Animatable to GlassAnchoredSheet",
                )
            }
        }

        for (overlayName in listOf("TabSwitcherOverlay.kt", "OmniboxOverlay.kt", "ReaderOverlay.kt")) {
            val overlayFile = File(sourceRootDir, "ui/browser/$overlayName")
            val overlayClean = stripKotlinComments(overlayFile.readText())
            if (overlayClean.contains("AnimatedVisibility")) {
                fail(
                    "MOTION-005",
                    overlayFile,
                    message = "$overlayName must not use AnimatedVisibility for modal enter/exit",
                )
            }
            if (overlayClean.contains("ModalScrimOverlay")) {
                fail(
                    "MOTION-005",
                    overlayFile,
                    message = "$overlayName must not use ModalScrimOverlay",
                )
            }
            val overlayStart = overlayClean.indexOf("GlassAnchoredOverlay(")
            if (overlayStart < 0) {
                fail("MOTION-005", overlayFile, message = "$overlayName must render using GlassAnchoredOverlay")
            } else {
                val callBlock = callArgumentBlock(overlayClean, overlayClean.indexOf('(', overlayStart))
                if (!Regex("""\bprogress\s*=""").containsMatchIn(callBlock)) {
                    fail(
                        "MOTION-005",
                        overlayFile,
                        lineOf(overlayClean, overlayStart),
                        "$overlayName must pass a caller-owned progress = Animatable to GlassAnchoredOverlay",
                    )
                }
            }
        }

        for (sheetName in listOf("DevToolsSheet", "MediaSnifferSheet")) {
            val sheetFile = File(sourceRootDir, "ui/browser/${sheetName}.kt")
            val sheetClean = stripKotlinComments(sheetFile.readText())
            val sheetStart = sheetClean.indexOf("GlassAnchoredSheet(")
            if (sheetStart < 0) {
                fail("MOTION-005", sheetFile, message = "$sheetName must render using GlassAnchoredSheet")
            } else {
                val callBlock = callArgumentBlock(sheetClean, sheetClean.indexOf('(', sheetStart))
                if (!Regex("""\bprogress\s*=""").containsMatchIn(callBlock)) {
                    fail(
                        "MOTION-005",
                        sheetFile,
                        lineOf(sheetClean, sheetStart),
                        "$sheetName must pass a caller-owned progress = Animatable to GlassAnchoredSheet",
                    )
                }
            }
        }

        val workspaceFile = File(sourceRootDir, "ui/browser/BrowserWorkspace.kt")
        val workspaceClean = stripKotlinComments(workspaceFile.readText())
        val chromeModalMatch = Regex("""val\s+chromeModalOpen\s*=\s*([^\n]+)""").find(workspaceClean)
        if (chromeModalMatch == null) {
            fail("MOTION-005", workspaceFile, message = "Missing val chromeModalOpen in BrowserWorkspace.kt")
        } else {
            val rhs = chromeModalMatch.groupValues[1]
            if (listOf(
                    "menuSheetVisible",
                    "menuModalOpen",
                    "tabSwitcherVisible",
                    "omniboxVisible",
                    "activeTool",
                    "readerVisible",
                    "anchoredModalOpen",
                ).any { rhs.contains(it) }
            ) {
                fail(
                    "MOTION-005",
                    workspaceFile,
                    lineOf(workspaceClean, chromeModalMatch.range.first),
                    "chromeModalOpen must not hide browser chrome while an anchored overlay is open",
                )
            }
        }

        val passwordStoreFile = File(sourceRootDir, "data/repository/PasswordStore.kt")
        val passwordStoreClean = stripKotlinComments(passwordStoreFile.readText())
        if (!Regex("""val\s+states\s*:\s*StateFlow<PasswordState>""").containsMatchIn(passwordStoreClean) ||
            !passwordStoreClean.contains(".stateIn(") ||
            !passwordStoreClean.contains("SharingStarted.Eagerly")
        ) {
            fail(
                "MOTION-006",
                passwordStoreFile,
                message = "PasswordStore.states must be a StateFlow backed by stateIn(..., SharingStarted.Eagerly, ...)",
            )
        }

        val passwordManagerFile = File(sourceRootDir, "ui/screens/PasswordManager.kt")
        val passwordManagerClean = stripKotlinComments(passwordManagerFile.readText())
        if (!Regex("""store\.states\.collectAsStateWithLifecycle\(\s*\)""").containsMatchIn(passwordManagerClean)) {
            fail(
                "MOTION-006",
                passwordManagerFile,
                message = "PasswordManagerSetting must collect store.states via collectAsStateWithLifecycle() with no fallback argument",
            )
        }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Motion design lint failed with ${violations.size} violation(s):\n" +
                    violations.joinToString("\n") { "  - $it" },
            )
        }
    }
}
