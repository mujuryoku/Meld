@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.meld.plugins

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.add
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.meld_plugins
import com.metrolist.shared.generated.resources.meld_plugins_add
import com.metrolist.shared.generated.resources.meld_plugins_confirm
import com.metrolist.shared.generated.resources.meld_plugins_failed
import com.metrolist.shared.generated.resources.meld_plugins_link
import com.metrolist.shared.generated.resources.meld_plugins_note
import com.metrolist.shared.generated.resources.meld_plugins_overview
import com.metrolist.shared.generated.resources.meld_plugins_remove
import com.metrolist.shared.ui.components.AlertDialog
import com.metrolist.shared.ui.components.PopupContent
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.settings.SettingsPageId
import com.metrolist.shared.ui.settings.SettingsTone
import com.metrolist.shared.ui.settings.SettingsUiRegistryBuilder
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Registers the page plugins are added and removed on. */
@Composable
@NonRestartableComposable
internal fun SettingsUiRegistryBuilder.pluginsPage(): SettingsPageId {
    val installed = Plugins.installed
    LaunchedEffect(Unit) { Plugins.update(now = true) }
    page(
        id = SettingsPageId.PLUGINS,
        title = stringResource(Res.string.meld_plugins),
        subtitle = stringResource(Res.string.meld_plugins_overview),
        icon = MetrolistIcons.Outlined.Extension,
        tone = SettingsTone.PURPLE,
    ) {
        val addTitle = stringResource(Res.string.meld_plugins_add)
        group("meldPluginsAdd", addTitle, footer = stringResource(Res.string.meld_plugins_note)) {
            custom("meldPluginLink", addTitle) { AddPlugin() }
        }
        installed.forEach { plugin ->
            group("meldPlugin:${plugin.source}", plugin.manifest.name) {
                switch(
                    id = "meldPluginOn:${plugin.source}",
                    title = plugin.manifest.name,
                    description = listOf(plugin.manifest.description, plugin.manifest.host, plugin.source).filter(String::isNotBlank).joinToString("\n"),
                    checked = plugin.enabled,
                ) { Plugins.setEnabled(plugin.source, it) }
                action(
                    id = "meldPluginRemove:${plugin.source}",
                    title = stringResource(Res.string.meld_plugins_remove, plugin.manifest.name),
                ) { Plugins.remove(plugin.source) }
            }
        }
    }
    return SettingsPageId.PLUGINS
}

@Composable
private fun AddPlugin() {
    val scope = rememberCoroutineScope()
    var link by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<InstalledPlugin?>(null) }

    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = link,
            onValueChange = {
                link = it
                failed = false
            },
            label = { Text(stringResource(Res.string.meld_plugins_link)) },
            placeholder = { Text("https://github.com/owner/plugin") },
            supportingText = if (failed) ({ Text(stringResource(Res.string.meld_plugins_failed)) }) else null,
            isError = failed,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                searching = true
                scope.launch {
                    try {
                        found = Plugins.find(link)
                        failed = found == null
                    } finally {
                        searching = false
                    }
                }
            },
            enabled = link.isNotBlank() && !searching,
            shapes = ButtonDefaults.shapes(),
        ) { Text(stringResource(Res.string.add)) }
    }

    // The user is told which site the plugin uses before anything of it is kept.
    PopupContent(found) { plugin ->
        AlertDialog(
            onDismissRequest = { found = null },
            title = { Text(plugin.manifest.name) },
            text = { Text(stringResource(Res.string.meld_plugins_confirm, plugin.source, plugin.manifest.host)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        Plugins.add(plugin)
                        link = ""
                        found = null
                    },
                    shapes = ButtonDefaults.shapes(),
                ) { Text(stringResource(Res.string.add)) }
            },
            dismissButton = {
                TextButton(onClick = { found = null }, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.cancel)) }
            },
        )
    }
}
