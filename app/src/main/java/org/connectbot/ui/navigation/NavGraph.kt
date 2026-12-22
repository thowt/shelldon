/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * Copyright 2025-2026 Kenny Root
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.connectbot.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavOptions
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import org.connectbot.data.EntityIds
import org.connectbot.data.entity.Host
import org.connectbot.shelldon.ui.hostimport.HostImportScreen
import org.connectbot.shelldon.ui.hostlist.ShelldonHostListScreen
import org.connectbot.shelldon.ui.keychain.ShelldonKeychainScreen
import org.connectbot.shelldon.ui.sftp.SftpScreen
import org.connectbot.shelldon.ui.snippets.ShelldonSnippetsScreen
import org.connectbot.shelldon.ui.sshimport.SshImportScreen
import org.connectbot.shelldon.ui.tunnels.ShelldonTunnelsScreen
import org.connectbot.shelldon.ui.vault.SecurityScreen
import org.connectbot.ui.screens.colors.ColorsScreen
import org.connectbot.ui.screens.colors.PaletteEditorScreen
import org.connectbot.ui.screens.console.ConsoleScreen
import org.connectbot.ui.screens.contact.ContactScreen
import org.connectbot.ui.screens.eula.EulaScreen
import org.connectbot.ui.screens.fido2.ImportFido2Screen
import org.connectbot.ui.screens.generatepubkey.GeneratePubkeyScreen
import org.connectbot.ui.screens.help.HelpScreen
import org.connectbot.ui.screens.hints.HintsScreen
import org.connectbot.ui.screens.hosteditor.HostEditorScreen
import org.connectbot.ui.screens.keyboard.KeyboardLayoutRoute
import org.connectbot.ui.screens.keyboard.KeyboardSettingsScreen
import org.connectbot.ui.screens.keyboard.LocalKeyboardUsageNavigator
import org.connectbot.ui.screens.knownhostlist.KnownHostListScreen
import org.connectbot.ui.screens.portforwardlist.PortForwardEditorScreen
import org.connectbot.ui.screens.portforwardlist.PortForwardListScreen
import org.connectbot.ui.screens.profiles.ProfileEditorScreen
import org.connectbot.ui.screens.profiles.ProfileListScreen
import org.connectbot.ui.screens.pubkeyeditor.PubkeyEditorScreen
import org.connectbot.ui.screens.pubkeylist.PubkeyListScreen
import org.connectbot.ui.screens.settings.SettingsScreen
import org.connectbot.util.IconStyle
import timber.log.Timber
import java.util.UUID

@Composable
fun ConnectBotNavHost(
    navController: NavHostController,
    onNavigateToConsole: (Host) -> Unit,
    modifier: Modifier = Modifier,
    startDestination: String = NavDestinations.HOST_LIST,
    makingShortcut: Boolean = false,
    onSelectShortcut: (Host, String?, IconStyle) -> Unit = { _, _, _ -> },
) {
    CompositionLocalProvider(
        LocalKeyboardUsageNavigator provides { usage ->
            val route = when (usage.kind) {
                "key" -> "keyboard_layout/${usage.ownerId}"
                "automation" -> "${NavDestinations.AUTOMATION_EDITOR}/${usage.ownerId}"
                "profile" -> "${NavDestinations.PROFILE_EDITOR}/${usage.ownerId}"
                else -> "${NavDestinations.HOST_EDITOR}?${NavArgs.HOST_ID}=${usage.ownerId}"
            }
            navController.navigateSafely(route)
        },
    ) {
        NavHost(
            navController = navController,
            startDestination = startDestination,
            modifier = modifier,
        ) {
            composable(NavDestinations.HOST_LIST) {
                // Settings and keys are bottom-bar tabs (see ShelldonShell), so the screen no longer links to them.
                ShelldonHostListScreen(
                    makingShortcut = makingShortcut,
                    onNavigateToConsole = onNavigateToConsole,
                    onSelectShortcut = onSelectShortcut,
                    onNavigateToEditHost = { host ->
                        navController.navigateSafely("${NavDestinations.HOST_EDITOR}?${NavArgs.HOST_ID}=${host.id}")
                    },
                    onNavigateToNewHost = { folderId ->
                        // The folder that is open in the list becomes the new host's folder.
                        if (folderId != null) {
                            navController.navigateSafely("${NavDestinations.HOST_EDITOR}?${NavArgs.GROUP_ID}=$folderId")
                        } else {
                            navController.navigateSafely(NavDestinations.HOST_EDITOR)
                        }
                    },
                    onNavigateToPortForwards = { host ->
                        navController.navigateSafely("${NavDestinations.PORT_FORWARD_LIST}/${host.id}")
                    },
                    onNavigateToProfiles = {
                        navController.navigateSafely(NavDestinations.PROFILES)
                    },
                    onNavigateToHelp = {
                        navController.navigateSafely(NavDestinations.HELP)
                    },
                    onNavigateToFiles = { host ->
                        navController.navigateSafely("${NavDestinations.SFTP}/${host.id}")
                    },
                    onNavigateToSshImport = {
                        navController.navigateSafely(NavDestinations.SSH_IMPORT)
                    },
                    onNavigateToRestoreBackup = {
                        navController.navigateSafely(NavDestinations.SECURITY_RESTORE)
                    },
                )
            }

            composable(
                route = "${NavDestinations.CONSOLE}/{${NavArgs.HOST_ID}}",
                arguments = listOf(
                    navArgument(NavArgs.HOST_ID) { type = NavType.StringType },
                ),
            ) {
                ConsoleScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToPortForwards = { hostIdForPortForwards ->
                        navController.navigateSafely("${NavDestinations.PORT_FORWARD_LIST}/$hostIdForPortForwards")
                    },
                    onNavigateToFiles = { hostIdForFiles ->
                        navController.navigateSafely("${NavDestinations.SFTP}/$hostIdForFiles")
                    },
                    onNavigateToSettings = {
                        navController.navigateSafely(NavDestinations.SETTINGS_HIGHLIGHT_CONN_PERSIST)
                    },
                )
            }

            composable(
                route = "${NavDestinations.HOST_EDITOR}?${NavArgs.HOST_ID}={${NavArgs.HOST_ID}}&${NavArgs.GROUP_ID}={${NavArgs.GROUP_ID}}",
                arguments = listOf(
                    navArgument(NavArgs.HOST_ID) {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument(NavArgs.GROUP_ID) {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                ),
            ) {
                HostEditorScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToProfile = { profileId ->
                        navController.navigateSafely("${NavDestinations.PROFILE_EDITOR}/$profileId")
                    },
                    onNavigateToAutomation = { hostId ->
                        navController.navigateSafely("${NavDestinations.AUTOMATION_EDITOR}/$hostId")
                    },
                    onNavigateToKnownHosts = { hostId ->
                        navController.navigateSafely("${NavDestinations.KNOWN_HOST_LIST}/$hostId")
                    },
                )
            }

            composable(
                route = "${NavDestinations.AUTOMATION_EDITOR}/{${NavArgs.HOST_ID}}",
                arguments = listOf(navArgument(NavArgs.HOST_ID) { type = NavType.StringType }),
            ) {
                org.connectbot.ui.screens.automation.AutomationEditorScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                )
            }

            composable(NavDestinations.KEYCHAIN) {
                ShelldonKeychainScreen(
                    onNavigateToGenerateKey = { navController.navigateSafely(NavDestinations.GENERATE_PUBKEY) },
                    onNavigateToImportFido2 = { navController.navigateSafely(NavDestinations.IMPORT_FIDO2) },
                    onNavigateToManageKeys = { navController.navigateSafely(NavDestinations.PUBKEY_LIST) },
                    onNavigateToEditKey = { keyId -> navController.navigateSafely("${NavDestinations.PUBKEY_EDITOR}/$keyId") },
                    onConnectHost = onNavigateToConsole,
                )
            }

            composable(NavDestinations.TUNNELS) {
                ShelldonTunnelsScreen(
                    onConnect = onNavigateToConsole,
                    onEditForward = { hostId, forwardId ->
                        navController.navigateSafely("${NavDestinations.PORT_FORWARD_EDITOR}/$hostId/${forwardId ?: EntityIds.NONE}")
                    },
                )
            }

            composable(NavDestinations.SNIPPETS) {
                ShelldonSnippetsScreen()
            }

            composable(
                route = "${NavDestinations.SFTP}/{${NavArgs.HOST_ID}}",
                arguments = listOf(navArgument(NavArgs.HOST_ID) { type = NavType.StringType }),
            ) {
                SftpScreen(onNavigateBack = { navController.safePopBackStack() })
            }

            composable(NavDestinations.PUBKEY_LIST) {
                PubkeyListScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToImportFido2 = { navController.navigateSafely(NavDestinations.IMPORT_FIDO2) },
                    onNavigateToGenerate = { navController.navigateSafely(NavDestinations.GENERATE_PUBKEY) },
                    onNavigateToEdit = { pubkey ->
                        navController.navigateSafely("${NavDestinations.PUBKEY_EDITOR}/${pubkey.id}")
                    },
                )
            }

            composable(
                route = "${NavDestinations.KNOWN_HOST_LIST}/{${NavArgs.HOST_ID}}",
                arguments = listOf(
                    navArgument(NavArgs.HOST_ID) { type = NavType.StringType },
                ),
            ) {
                KnownHostListScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                )
            }

            composable(NavDestinations.IMPORT_FIDO2) {
                ImportFido2Screen(onNavigateBack = { navController.safePopBackStack() })
            }

            composable(NavDestinations.GENERATE_PUBKEY) {
                GeneratePubkeyScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                )
            }

            composable(
                route = "${NavDestinations.PUBKEY_EDITOR}/{${NavArgs.PUBKEY_ID}}",
                arguments = listOf(
                    navArgument(NavArgs.PUBKEY_ID) { type = NavType.StringType },
                ),
            ) {
                PubkeyEditorScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                )
            }

            composable(
                route = "${NavDestinations.PORT_FORWARD_LIST}/{${NavArgs.HOST_ID}}",
                arguments = listOf(
                    navArgument(NavArgs.HOST_ID) { type = NavType.StringType },
                ),
            ) { entry ->
                PortForwardListScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToEditor = { forwardId ->
                        entry.arguments?.getString(NavArgs.HOST_ID)?.let { hostId ->
                            navController.navigateSafely("${NavDestinations.PORT_FORWARD_EDITOR}/$hostId/${forwardId ?: EntityIds.NONE}")
                        }
                    },
                )
            }

            composable(
                route = "${NavDestinations.PORT_FORWARD_EDITOR}/{${NavArgs.HOST_ID}}/{${NavArgs.FORWARD_ID}}",
                arguments = listOf(
                    navArgument(NavArgs.HOST_ID) { type = NavType.StringType },
                    navArgument(NavArgs.FORWARD_ID) { type = NavType.StringType },
                ),
            ) {
                PortForwardEditorScreen(onNavigateBack = { navController.safePopBackStack() })
            }

            composable(
                route = "${NavDestinations.SETTINGS}?highlight={highlight}",
                arguments = listOf(
                    navArgument("highlight") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) {
                val highlight = it.arguments?.getString("highlight")
                SettingsScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    highlightItem = highlight,
                    onNavigateToKeyboard = { navController.navigateSafely("keyboard_settings") },
                    onNavigateToSecurity = { navController.navigateSafely(NavDestinations.SECURITY) },
                )
            }

            composable(NavDestinations.SECURITY) {
                SecurityScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToSshImport = { navController.navigateSafely(NavDestinations.SSH_IMPORT) },
                )
            }
            composable(NavDestinations.SECURITY_RESTORE) {
                SecurityScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToSshImport = { navController.navigateSafely(NavDestinations.SSH_IMPORT) },
                    restoreOnOpen = true,
                )
            }
            composable(NavDestinations.SSH_IMPORT) {
                SshImportScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onImportFromOtherApp = { navController.navigateSafely(NavDestinations.HOST_IMPORT) },
                )
            }
            composable(NavDestinations.HOST_IMPORT) {
                HostImportScreen(onNavigateBack = { navController.safePopBackStack() })
            }

            composable("keyboard_layout/{layoutId}", arguments = listOf(navArgument("layoutId") { type = NavType.StringType })) { entry ->
                KeyboardLayoutRoute(java.util.UUID.fromString(entry.arguments?.getString("layoutId")), onNavigateBack = { navController.safePopBackStack() })
            }
            composable("keyboard_settings") {
                KeyboardSettingsScreen(onNavigateBack = { navController.safePopBackStack() })
            }

            composable(NavDestinations.COLORS) {
                ColorsScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToPaletteEditor = { schemeId ->
                        navController.navigateSafely("${NavDestinations.PALETTE_EDITOR}/$schemeId")
                    },
                )
            }

            composable(
                route = "${NavDestinations.PALETTE_EDITOR}/{${NavArgs.SCHEME_ID}}",
                arguments = listOf(
                    navArgument(NavArgs.SCHEME_ID) { type = NavType.StringType },
                ),
            ) {
                PaletteEditorScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToDuplicate = { newSchemeId ->
                        navController.navigate(
                            route = "${NavDestinations.PALETTE_EDITOR}/$newSchemeId",
                            navOptions = NavOptions.Builder()
                                .setPopUpTo(
                                    route = "${NavDestinations.PALETTE_EDITOR}/{${NavArgs.SCHEME_ID}}",
                                    inclusive = true,
                                )
                                .build(),
                        )
                    },
                )
            }

            composable(NavDestinations.PROFILES) {
                ProfileListScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToEdit = { profile ->
                        navController.navigateSafely("${NavDestinations.PROFILE_EDITOR}/${profile.id}")
                    },
                    onNavigateToColors = {
                        navController.navigateSafely(NavDestinations.COLORS)
                    },
                )
            }

            composable(
                route = "${NavDestinations.PROFILE_EDITOR}/{${NavArgs.PROFILE_ID}}",
                arguments = listOf(
                    navArgument(NavArgs.PROFILE_ID) { type = NavType.StringType },
                ),
            ) {
                ProfileEditorScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToColors = {
                        navController.navigateSafely(NavDestinations.COLORS)
                    },
                )
            }

            composable(NavDestinations.HELP) {
                HelpScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                    onNavigateToHints = { navController.navigateSafely(NavDestinations.HINTS) },
                    onNavigateToEula = { navController.navigateSafely(NavDestinations.EULA) },
                    onNavigateToContact = { navController.navigateSafely(NavDestinations.CONTACT) },
                )
            }

            composable(NavDestinations.CONTACT) {
                ContactScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                )
            }

            composable(NavDestinations.EULA) {
                EulaScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                )
            }

            composable(NavDestinations.HINTS) {
                HintsScreen(
                    onNavigateBack = { navController.safePopBackStack() },
                )
            }
        }
    }
}

/**
 * If the lifecycle is not resumed it means this NavBackStackEntry already processed a nav event.
 *
 * This is used to de-duplicate navigation events.
 */
private fun NavBackStackEntry?.lifecycleIsResumed() = this?.lifecycle?.currentState == Lifecycle.State.RESUMED

/**
 * Safely pops the back stack, preventing double navigation when the user rapidly taps
 * the back button. This checks if the current destination's lifecycle state is RESUMED
 * before allowing the navigation to proceed.
 */
internal fun NavHostController.safePopBackStack() = if (currentBackStackEntry.lifecycleIsResumed()) popBackStack() else false

/**
 * A more robust navigate function that avoids navigating to the
 * same destination currently on screen.
 *
 * This checks the destination of the navigation action against the current
 * destination.
 *
 * @param route The destination route to navigate to.
 * @param navOptions Optional NavOptions to apply to this navigation.
 */
fun NavController.navigateSafely(
    route: String,
    navOptions: NavOptions? = null,
) {
    // Find the destination for the given route.
    val destination = graph.findNode(route)

    if (destination != null) {
        // Check if the target destination is the same as the current one.
        if (destination.id != currentDestination?.id) {
            navigate(route, navOptions)
        }
    } else {
        Timber.w("Navigating to unknown NavGraph destination $route")
        navigate(route, navOptions)
    }
}

/** Opens the requested session with its own ViewModel when switching consoles. */
fun NavController.navigateToConsole(hostId: UUID) {
    val sameConsole = currentDestination?.route == "${NavDestinations.CONSOLE}/{${NavArgs.HOST_ID}}" &&
        currentBackStackEntry?.arguments?.getString(NavArgs.HOST_ID) == hostId.toString()
    navigate("${NavDestinations.CONSOLE}/$hostId") {
        launchSingleTop = sameConsole
    }
}
