package io.github.friendlywizard23.offzap.ui.about

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.friendlywizard23.offzap.BuildConfig
import io.github.friendlywizard23.offzap.R
import io.github.friendlywizard23.offzap.ui.common.BackButton
import io.github.friendlywizard23.offzap.ui.common.SectionTitle
import io.github.friendlywizard23.offzap.ui.theme.LocalArchiveColors
import io.github.friendlywizard23.offzap.ui.theme.archiveTopBarColors
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A component bundled in the APK and the license it is distributed under. */
private class Component(val name: String, val purpose: String, val license: String, val text: LicenseText?)

private val COMPONENTS = listOf(
    Component(
        "AndroidX and Jetpack Compose",
        "Screens, navigation, Room database layer, Material icons",
        "Apache License 2.0",
        LicenseText.APACHE_2,
    ),
    Component("Kotlin and kotlinx.coroutines", "Language runtime", "Apache License 2.0", LicenseText.APACHE_2),
    Component("AndroidX Media3 and Guava", "Video, voice message and audio playback", "Apache License 2.0", LicenseText.APACHE_2),
    Component("Coil and Okio", "Images, GIFs, stickers and video thumbnails", "Apache License 2.0", LicenseText.APACHE_2),
    Component("libphonenumber", "Matching phone numbers from the contacts file", "Apache License 2.0", LicenseText.APACHE_2),
    Component("Bouncy Castle", "Decrypting crypt15 backups (AES-GCM)", "Bouncy Castle License (MIT)", LicenseText.BOUNCY_CASTLE),
    Component("SQLCipher for Android", "Encrypted archive database", "BSD 3-Clause License", LicenseText.SQLCIPHER),
    Component("SQLite", "Database engine, part of SQLCipher", "Public domain", null),
    Component(
        "desugar_jdk_libs",
        "Date and time support on Android 6 and 7",
        "GPL v2 with the Classpath Exception",
        LicenseText.GPL2_CLASSPATH,
    ),
)

private const val SOURCE_URL = "https://github.com/FriendlyWizard23/Off-Zap"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    var shown by rememberSaveable { mutableStateOf<LicenseText?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("About") },
                navigationIcon = { BackButton(onBack) },
                colors = archiveTopBarColors(),
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Header()

            SectionTitle("Privacy")
            Paragraph(
                "Off-Zap works entirely on this device. It has no internet permission, so nothing can " +
                    "be sent anywhere: no analytics, advertising, crash reports or tracking.",
            )
            Paragraph(
                "Files are opened through the system file picker, which gives Off-Zap access only to the " +
                    "files and folders you choose. They are only read, never modified.",
            )
            Paragraph(
                "The 64-digit backup key is only used to decrypt the backup during the import. It is never " +
                    "saved, and it is erased from memory and from the import screen once it is no longer needed.",
            )

            SectionTitle("Storage")
            Paragraph(
                "Each archive is stored in Off-Zap's private storage. Its database is encrypted with " +
                    "SQLCipher, using a random key that is itself encrypted by a key kept in the Android " +
                    "Keystore. Media files are protected by Android's app sandbox and device encryption, " +
                    "but are not encrypted a second time.",
            )
            Paragraph(
                "Archives are excluded from Android's cloud and device-to-device backups. Uninstalling " +
                    "Off-Zap or clearing its storage deletes them: export an archive to keep a long-term copy. " +
                    "Exports are not encrypted, so keep them somewhere safe.",
            )

            SectionTitle("License")
            Paragraph("Off-Zap is free and open-source software, released under the MIT License.")
            TextButton(onClick = { shown = LicenseText.OFF_ZAP }, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text("Read the license")
            }

            SectionTitle("Open-source components")
            Paragraph("Off-Zap is built with these components. Tap one to read its license.")
            COMPONENTS.forEach { component -> ComponentRow(component) { shown = component.text } }

            SectionTitle("Source code")
            SelectionContainer {
                Text(
                    SOURCE_URL,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalArchiveColors.current.accent,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            SectionTitle("Disclaimer")
            Paragraph(
                "Off-Zap is an independent project. It is not affiliated with, endorsed or sponsored by " +
                    "WhatsApp LLC or Meta Platforms, Inc. WhatsApp is a trademark of WhatsApp LLC.",
            )
        }
    }

    shown?.let { license -> LicenseDialog(license, onDismiss = { shown = null }) }
}

@Composable
private fun Header() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(colorResource(R.color.brand_green)),
        )
        Text(
            "Off-Zap",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "An offline, read-only viewer for WhatsApp backups.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun Paragraph(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun ComponentRow(component: Component, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = component.text != null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(component.name, style = MaterialTheme.typography.bodyLarge)
        Text(
            component.purpose,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            component.license,
            style = MaterialTheme.typography.bodySmall,
            color = LocalArchiveColors.current.accent,
        )
    }
}

@Composable
private fun LicenseDialog(license: LicenseText, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text by produceState<String?>(initialValue = null, license) {
        value = withContext(Dispatchers.IO) {
            try {
                LicenseText.reflow(context.assets.open(license.asset).bufferedReader().use { it.readText() })
            } catch (e: IOException) {
                "The license text could not be loaded."
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text(license.title) },
        text = {
            SelectionContainer(Modifier.verticalScroll(rememberScrollState())) {
                Text(text ?: "Loading…", style = MaterialTheme.typography.bodySmall)
            }
        },
    )
}
