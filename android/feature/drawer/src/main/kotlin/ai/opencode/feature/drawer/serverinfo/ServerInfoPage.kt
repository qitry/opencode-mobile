package ai.opencode.feature.drawer.serverinfo

import ai.opencode.core.R as CoreR
import ai.opencode.core.diagnostics.HidesFromScreenshots
import ai.opencode.core.store.Store
import ai.opencode.core.store.collectState
import ai.opencode.core.ui.AlertTextFields
import ai.opencode.core.ui.OpenCodeAlertDialog
import ai.opencode.core.ui.OpenCodeContentUnavailable
import ai.opencode.core.ui.OpenCodeIconButton
import ai.opencode.core.ui.OpenCodeIconButtonStyle
import ai.opencode.core.ui.OpenCodeSecondaryButton
import ai.opencode.core.ui.OpenCodeSurfaces
import ai.opencode.core.ui.OpenCodeTextStyles
import ai.opencode.core.ui.OpenCodeTextField
import ai.opencode.core.ui.OpenCodeTheme
import ai.opencode.core.ui.OpenCodeTopBar
import ai.opencode.core.ui.OpenCodeTopBarBackButton
import ai.opencode.core.ui.SFSymbol
import ai.opencode.core.ui.openCodeGlassBlur
import ai.opencode.core.ui.openCodeHairline
import ai.opencode.feature.drawer.R
import ai.opencode.feature.drawer.style.DrawerPinnedEntryRow
import ai.opencode.feature.drawer.style.drawerGlassTint
import ai.opencode.feature.settings.serverdetails.ServerDetailsFeature
import ai.opencode.server.OpenCodeServer
import ai.opencode.server.friendlyName
import ai.opencode.server.model.OpenCodeAccount
import ai.opencode.server.model.OpenCodeAutocompleteSkill
import ai.opencode.server.model.OpenCodeMCPServer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** The pinned Server Info row under the drawer's title and search. */
@Composable
internal fun ServerInfoEntryRow(server: OpenCodeServer, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val title = stringResource(R.string.drawer_server_info_title)
    DrawerPinnedEntryRow(
        title = title,
        systemImage = SFSymbol.ServerRack.sfName,
        onClick = onClick,
        contentDescription = stringResource(R.string.drawer_server_info_description, server.friendlyName),
        modifier = modifier.testTag("drawer-server-info"),
    )
}

/** Server Info as a full-screen glass page: connection details, MCP servers, accounts and skills. */
@Composable
internal fun ServerInfoPage(
    server: OpenCodeServer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = OpenCodeTheme.colors
    val store = remember(server) { Store(ServerInfoFeature.State(server), ServerInfoFeature()) }
    DisposableEffect(store) {
        onDispose {
            store.send(ServerInfoFeature.Action.Disappeared)
            store.close()
        }
    }
    LaunchedEffect(store) { store.send(ServerInfoFeature.Action.Task) }
    val state by store.collectState()
    val details = state.details
    val capabilities = details.capabilities

    Column(
        modifier
            .fillMaxSize()
            .openCodeGlassBlur(shape = RectangleShape, tint = colors.drawerGlassTint, blurRadius = 28.dp),
    ) {
        OpenCodeTopBar(
            title = {
                Text(
                    stringResource(R.string.drawer_server_info_title),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigation = { OpenCodeTopBarBackButton(onClick = onBack) },
            actions = {
                OpenCodeIconButton(
                    symbol = SFSymbol.ArrowClockwise,
                    contentDescription = stringResource(R.string.drawer_server_info_refresh),
                    onClick = { store.send(ServerInfoFeature.Action.RefreshTapped) },
                    style = OpenCodeIconButtonStyle.Standard,
                    modifier = Modifier.testTag("server-info-refresh"),
                )
            },
            containerColor = Color.Transparent,
        )
        Box(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when {
                    capabilities == null && details.error != null ->
                        OpenCodeContentUnavailable(
                            symbol = SFSymbol.ExclamationmarkTriangle,
                            title = stringResource(R.string.drawer_server_info_load_failed_title),
                            description = details.error,
                            action = stringResource(CoreR.string.common_try_again),
                            onAction = { store.send(ServerInfoFeature.Action.RefreshTapped) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    capabilities == null && details.isLoading ->
                        Box(Modifier.fillMaxWidth().heightIn(min = 240.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    capabilities == null -> Unit
                    else -> {
                        ServerConnectionCard(server = server, version = state.version, directory = capabilities.location)
                        McpServersCard(
                            servers = details.mcpServers,
                            error = details.mcpError,
                            onAction = { action -> store.send(ServerInfoFeature.Action.Details(action)) },
                        )
                        AccountsCard(capabilities.accounts)
                        SkillsCard(capabilities.skills)
                    }
                }
            }
        }
    }

    if (details.awaitingCode) {
        val instructions = details.signIn?.attempt?.instructions.orEmpty()
        SignInCodeAlert(
            instructions = instructions,
            onSubmit = { code -> store.send(ServerInfoFeature.Action.Details(ServerDetailsFeature.Action.CodeSubmitted(code))) },
            onDismiss = { store.send(ServerInfoFeature.Action.Details(ServerDetailsFeature.Action.CodeCancelled)) },
        )
    }
    HidesFromScreenshots(shown = details.awaitingCode)
}

@Composable
private fun InfoCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = OpenCodeTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(OpenCodeSurfaces.color.copy(alpha = 0.72f), shape)
            .openCodeHairline(shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            title,
            style = OpenCodeTextStyles.headline.copy(fontWeight = FontWeight.SemiBold),
            color = colors.text,
            modifier = Modifier.semantics { heading() },
        )
        content()
    }
}

@Composable
private fun InfoValueRow(label: String, value: String) {
    val colors = OpenCodeTheme.colors
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            style = OpenCodeTextStyles.footnote,
            color = colors.secondaryText,
            modifier = Modifier.widthIn(min = 92.dp),
        )
        Text(
            value,
            style = OpenCodeTextStyles.subheadline,
            color = colors.text,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ServerConnectionCard(server: OpenCodeServer, version: String?, directory: String?) {
    val auth = when {
        server.password.isEmpty() -> stringResource(R.string.drawer_server_info_auth_none)
        server.usesPairingToken -> stringResource(R.string.drawer_server_info_auth_pairing)
        else -> stringResource(R.string.drawer_server_info_auth_password)
    }
    InfoCard(title = stringResource(R.string.drawer_server_info_title)) {
        InfoValueRow(stringResource(R.string.drawer_server_info_name), server.friendlyName)
        InfoValueRow(stringResource(R.string.drawer_server_info_address), server.url)
        InfoValueRow(
            stringResource(R.string.drawer_server_info_version),
            version ?: stringResource(R.string.drawer_server_info_mcp_unknown),
        )
        InfoValueRow(stringResource(R.string.drawer_server_info_authentication), auth)
        if (!directory.isNullOrBlank()) {
            InfoValueRow(stringResource(R.string.drawer_server_info_directory), directory)
        }
    }
}

@Composable
private fun McpServersCard(
    servers: List<OpenCodeMCPServer>,
    error: String?,
    onAction: (ServerDetailsFeature.Action) -> Unit,
) {
    val colors = OpenCodeTheme.colors
    InfoCard(title = stringResource(R.string.drawer_server_info_mcp)) {
        if (error != null) {
            Text(error, style = OpenCodeTextStyles.footnote, color = colors.warning)
        }
        if (servers.isEmpty()) {
            Text(
                stringResource(R.string.drawer_server_info_mcp_empty),
                style = OpenCodeTextStyles.subheadline,
                color = colors.secondaryText,
            )
        } else {
            for (server in servers) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            server.name,
                            style = OpenCodeTextStyles.subheadline.copy(fontWeight = FontWeight.Medium),
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            mcpStatusText(server.status),
                            style = OpenCodeTextStyles.footnote,
                            color = colors.secondaryText,
                        )
                    }
                    if (server.status == OpenCodeMCPServer.Status.Pending) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.secondaryText)
                    } else {
                        val action = ServerDetailsFeature.Action.primaryAction(server)
                        if (action != null) {
                            OpenCodeSecondaryButton(
                                text = mcpActionLabel(server.status),
                                onClick = { onAction(action) },
                                modifier = Modifier.testTag("server-info-mcp-${server.name}"),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun mcpStatusText(status: OpenCodeMCPServer.Status): String = when (status) {
    OpenCodeMCPServer.Status.Connected -> stringResource(R.string.drawer_server_info_mcp_connected)
    OpenCodeMCPServer.Status.Pending -> stringResource(R.string.drawer_server_info_mcp_connecting)
    OpenCodeMCPServer.Status.Disabled -> stringResource(R.string.drawer_server_info_mcp_off)
    is OpenCodeMCPServer.Status.Failed -> stringResource(R.string.drawer_server_info_mcp_failed)
    is OpenCodeMCPServer.Status.NeedsAuth -> stringResource(R.string.drawer_server_info_mcp_needs_auth)
    is OpenCodeMCPServer.Status.Unknown -> stringResource(R.string.drawer_server_info_mcp_unknown)
}

@Composable
private fun mcpActionLabel(status: OpenCodeMCPServer.Status): String = when (status) {
    is OpenCodeMCPServer.Status.NeedsAuth -> stringResource(R.string.drawer_server_info_sign_in)
    OpenCodeMCPServer.Status.Connected -> stringResource(R.string.drawer_server_info_disconnect)
    else -> stringResource(R.string.drawer_server_info_connect)
}

@Composable
private fun AccountsCard(accounts: List<OpenCodeAccount>) {
    val colors = OpenCodeTheme.colors
    InfoCard(title = stringResource(R.string.drawer_server_info_accounts)) {
        if (accounts.isEmpty()) {
            Text(
                stringResource(R.string.drawer_server_info_accounts_empty),
                style = OpenCodeTextStyles.subheadline,
                color = colors.secondaryText,
            )
        } else {
            for (account in accounts) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        account.label.ifEmpty { account.provider },
                        style = OpenCodeTextStyles.subheadline.copy(fontWeight = FontWeight.Medium),
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (account.provider.isNotEmpty() && account.provider != account.label) {
                        Text(
                            account.provider,
                            style = OpenCodeTextStyles.footnote,
                            color = colors.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SkillsCard(skills: List<OpenCodeAutocompleteSkill>) {
    val colors = OpenCodeTheme.colors
    InfoCard(title = stringResource(R.string.drawer_server_info_skills)) {
        if (skills.isEmpty()) {
            Text(
                stringResource(R.string.drawer_server_info_skills_empty),
                style = OpenCodeTextStyles.subheadline,
                color = colors.secondaryText,
            )
        } else {
            for (skill in skills) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        skill.name,
                        style = OpenCodeTextStyles.subheadline.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium),
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    skill.description?.takeIf { it.isNotBlank() }?.let { description ->
                        Text(
                            description,
                            style = OpenCodeTextStyles.footnote,
                            color = colors.secondaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SignInCodeAlert(
    instructions: String,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var code by rememberSaveable { mutableStateOf("") }
    OpenCodeAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.drawer_server_info_paste_code_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (instructions.isNotEmpty()) Text(instructions)
                OpenCodeTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = stringResource(R.string.drawer_server_info_code_label),
                    trailingIcon = AlertTextFields.clearButton(code) { code = "" },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSubmit(code)
                code = ""
            }) { Text(stringResource(R.string.drawer_server_info_sign_in)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(CoreR.string.common_cancel)) }
        },
    )
}
