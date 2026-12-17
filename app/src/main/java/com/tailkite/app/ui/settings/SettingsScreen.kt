package com.tailkite.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tailkite.app.BuildConfig
import com.tailkite.app.core.engine.LibTailscaleBridge
import com.tailkite.app.model.AccountProfile
import com.tailkite.app.model.AppLanguage
import com.tailkite.app.model.AuthType
import com.tailkite.app.model.ThemeMode
import com.tailkite.app.ui.TailkiteUiState
import com.tailkite.app.ui.components.SynoCard
import com.tailkite.app.ui.components.SynoPillBadge
import com.tailkite.app.ui.components.SynoSectionHeader
import com.tailkite.app.ui.components.SynoSegmentedSelector
import com.tailkite.app.ui.i18n.LocalStrings
import com.tailkite.app.ui.theme.TailkiteSemanticColors

@Composable
fun SettingsScreen(
    state: TailkiteUiState,
    onSwitchAccount: (String) -> Unit,
    onSaveAccount: (AccountProfile, Boolean) -> Unit,
    onDeleteAccount: (String) -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onAddAccountLogin: () -> Unit
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    var editingAccount by remember { mutableStateOf<AccountProfile?>(null) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var showLicenseDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = strings.settingsTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp)
            )
        }

        // 1. 多账号持久化列表与快速切换
        item {
            SynoSectionHeader(
                title = "${strings.accountsSectionPrefix} (${state.accounts.size})",
                trailing = {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .clickable(onClick = onAddAccountLogin)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = strings.addAccountBtn,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = strings.addAccountBtn,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            )
        }

        if (state.accounts.isEmpty()) {
            item {
                SynoCard {
                    Text(
                        text = strings.noAccountHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(state.accounts, key = { it.id }) { account ->
                val isActive = account.id == state.activeAccount?.id
                AccountProfileCard(
                    account = account,
                    isActive = isActive,
                    onSwitch = { onSwitchAccount(account.id) },
                    onEdit = {
                        editingAccount = account
                        showAccountDialog = true
                    },
                    onDelete = { onDeleteAccount(account.id) }
                )
            }
        }

        // 2. 外观设置（界面外观 + 界面语言）
        item {
            SynoSectionHeader(title = strings.appearanceSection)
            Spacer(modifier = Modifier.height(6.dp))
            SynoCard {
                Text(
                    text = strings.uiThemeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                SynoSegmentedSelector(
                    options = ThemeMode.entries,
                    selected = state.themeMode,
                    labelProvider = { strings.themeModeLabel(it) },
                    onSelect = onSelectTheme
                )
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = strings.uiLanguageLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                SynoSegmentedSelector(
                    options = AppLanguage.entries,
                    selected = state.appLanguage,
                    labelProvider = { strings.appLanguageLabel(it) },
                    onSelect = onSelectLanguage
                )
            }
        }

        // 3. 内核状态
        item {
            SynoSectionHeader(title = strings.kernelSection)
            Spacer(modifier = Modifier.height(6.dp))
            SynoCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.kernelLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SynoPillBadge(
                        text = if (LibTailscaleBridge.IS_NATIVE_AAR_AVAILABLE) strings.kernelLoaded else strings.kernelNotLoaded,
                        dotColor = if (LibTailscaleBridge.IS_NATIVE_AAR_AVAILABLE)
                            TailkiteSemanticColors.OnlineGreen else TailkiteSemanticColors.DangerRed
                    )
                }
            }
        }

        // 4. 关于区域
        item {
            SynoSectionHeader(title = strings.aboutSection)
            Spacer(modifier = Modifier.height(6.dp))
            SynoCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AboutInfoRow(
                        label = strings.versionLabel,
                        value = "v${BuildConfig.VERSION_NAME}"
                    )
                    AboutInfoRow(
                        label = strings.projectLabel,
                        value = "github.com/oopsunix/tailkite",
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/oopsunix/tailkite"))
                                )
                            }
                        }
                    )
                    AboutInfoRow(
                        label = strings.kernelRepoLabel,
                        value = "github.com/tailscale/tailscale-android",
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/tailscale/tailscale-android"))
                                )
                            }
                        }
                    )
                    AboutInfoRow(
                        label = strings.openSourceLicensesLabel,
                        value = "GPL-3.0 / BSD-3-Clause",
                        onClick = { showLicenseDialog = true }
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(12.dp)) }
    }

    if (showAccountDialog) {
        AccountEditorDialog(
            initial = editingAccount,
            onDismiss = { showAccountDialog = false },
            onSave = { profile, activate ->
                onSaveAccount(profile, activate)
                showAccountDialog = false
            }
        )
    }

    if (showLicenseDialog) {
        OpenSourceLicensesDialog(onDismiss = { showLicenseDialog = false })
    }
}

@Composable
private fun AccountProfileCard(
    account: AccountProfile,
    isActive: Boolean,
    onSwitch: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    SynoCard(
        containerColor = if (isActive) MaterialTheme.colorScheme.surfaceContainerHigh
        else MaterialTheme.colorScheme.surfaceContainerLow,
        onClick = { if (!isActive) onSwitch() }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            if (isActive) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isActive) Icons.Outlined.CheckCircle else Icons.Outlined.PersonOutline,
                        contentDescription = null,
                        tint = if (isActive) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = account.email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "编辑账号",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = "删除账号",
                        tint = TailkiteSemanticColors.DangerRed,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SynoPillBadge(text = account.authType.label)
            if (account.tailnetDnsName.isNotBlank()) {
                SynoPillBadge(text = account.tailnetDnsName)
            }
        }
    }
}

@Composable
private fun AboutInfoRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(modifier = Modifier.width(12.dp))
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (onClick != null) {
                Spacer(modifier = Modifier.width(5.dp))
                Icon(
                    imageVector = Icons.Outlined.OpenInNew,
                    contentDescription = label,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
private fun OpenSourceLicensesDialog(onDismiss: () -> Unit) {
    val strings = LocalStrings.current
    val scrollState = rememberScrollState()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = strings.openSourceLicensesLabel,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "TailKite (GNU GPL v3.0)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "TailKite is free software licensed under the GNU General Public License v3.0.\n" +
                        "TailKite is an independent, unofficial third-party Android client and is not affiliated with, endorsed by, or sponsored by Tailscale Inc. \"Tailscale\" is a trademark of Tailscale Inc.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = "tailscale/tailscale-android (BSD-3-Clause)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = TAILSCALE_BSD_3_CLAUSE_LICENSE,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    text = "Other Libraries (Apache-2.0)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Jetpack Compose, AndroidX, Kotlin, kotlinx.serialization, OkHttp.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.closeBtn)
            }
        }
    )
}

private const val TAILSCALE_BSD_3_CLAUSE_LICENSE = """Copyright (c) 2020 Tailscale & AUTHORS. All rights reserved.

Redistribution and use in source and binary forms, with or without modification, are permitted provided that the following conditions are met:

* Redistributions of source code must retain the above copyright notice, this list of conditions and the following disclaimer.
* Redistributions in binary form must reproduce the above copyright notice, this list of conditions and the following disclaimer in the documentation and/or other materials provided with the distribution.
* Neither the name of Tailscale Inc. nor the names of its contributors may be used to endorse or promote products derived from this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE."""

@Composable
private fun AccountEditorDialog(
    initial: AccountProfile?,
    onDismiss: () -> Unit,
    onSave: (AccountProfile, Boolean) -> Unit
) {
    val strings = LocalStrings.current
    var displayName by remember { mutableStateOf(initial?.displayName ?: "") }
    val email = initial?.email ?: "--"
    val tailnet = initial?.tailnet ?: "-"
    val tailnetDnsName = initial?.tailnetDnsName?.ifBlank { "--" } ?: "--"
    var authType by remember { mutableStateOf(initial?.authType ?: AuthType.API_KEY) }
    var apiKey by remember { mutableStateOf(initial?.apiKey ?: "") }
    var clientId by remember { mutableStateOf(initial?.oauthClientId ?: "") }
    var clientSecret by remember { mutableStateOf(initial?.oauthClientSecret ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = strings.editAccountTitle,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text(strings.accountAliasLabel) },
                    placeholder = { Text(strings.accountAliasPlaceholder) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = {},
                    label = { Text(strings.accountEmailLabel) },
                    readOnly = true,
                    enabled = false,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tailnet,
                    onValueChange = {},
                    label = { Text(strings.tailnetNameLabel) },
                    readOnly = true,
                    enabled = false,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tailnetDnsName,
                    onValueChange = {},
                    label = { Text(strings.tailnetDnsNameLabel) },
                    readOnly = true,
                    enabled = false,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SynoSegmentedSelector(
                    options = AuthType.entries,
                    selected = authType,
                    labelProvider = {
                        when (it) {
                            AuthType.API_KEY -> "API Key"
                            AuthType.OAUTH_CLIENT -> "OAuth"
                        }
                    },
                    onSelect = { authType = it }
                )

                when (authType) {
                    AuthType.API_KEY -> {
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            label = { Text("Tailscale API Access Token") },
                            placeholder = { Text("tskey-api-...") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    AuthType.OAUTH_CLIENT -> {
                        OutlinedTextField(
                            value = clientId,
                            onValueChange = { clientId = it },
                            label = { Text("OAuth Client ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = clientSecret,
                            onValueChange = { clientSecret = it },
                            label = { Text("OAuth Client Secret") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val profile = AccountProfile(
                        id = initial?.id ?: "",
                        displayName = displayName.trim().ifBlank { "Tailnet" },
                        email = initial?.email ?: "user@tailscale",
                        tailnet = initial?.tailnet ?: "-",
                        tailnetDnsName = initial?.tailnetDnsName.orEmpty(),
                        authType = authType,
                        apiKey = apiKey.trim(),
                        oauthClientId = clientId.trim(),
                        oauthClientSecret = clientSecret.trim(),
                        cachedTailscaleIp = initial?.cachedTailscaleIp.orEmpty(),
                        cachedHostname = initial?.cachedHostname.orEmpty(),
                        isLoggedIn = true
                    )
                    onSave(profile, initial == null)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(strings.saveBtn)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancelBtn)
            }
        }
    )
}
