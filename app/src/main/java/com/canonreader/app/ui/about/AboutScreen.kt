package com.canonreader.app.ui.about

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.canonreader.app.BuildConfig
import com.canonreader.app.ui.components.TitleRibbon
import com.canonreader.app.ui.theme.CanonOnRibbon

@Composable
fun AboutScreen(onBack: () -> Unit) {
    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        topBar = {
            TitleRibbon(
                title = "About",
                navigation = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = CanonOnRibbon)
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("The Canon", style = MaterialTheme.typography.headlineSmall)
            Para(
                "Thirty authors from Homer to Joyce, in short passages and in whole " +
                    "books read a part at a time. Up to three books can be on the go. Each waits at the part " +
                    "you're up to for as long as you like, and finishing a part brings the next book forward. " +
                    "Below them are four books at random, each at the first part you haven't read. Finish them and four more come, or shuffle for another set.",
            )
            Heading("What's changed, and what hasn't")
            Para(
                "Not a word of the text. Each post is a passage cut at the author's own boundaries: a section, " +
                    "an aphorism, a scene, a sonnet or a chapter. In the first " +
                    "works added, long chapters are divided between whole paragraphs or speeches; in the rest they are never cut, however long. " +
                    "Headlines are the author's own headings where they exist, and otherwise the passage's opening " +
                    "words. The line under each headline says where the passage sits in the work.",
            )
            Heading("Where the text comes from")
            Para(
                "Most texts are the Standard Ebooks editions. Montaigne, Bacon, Goethe, Schopenhauer, Mill's " +
                    "Utilitarianism, Hume's Dialogues and essays, Njal, Calderón, Browne, La Rochefoucauld, Cather and most of Nietzsche come from Project Gutenberg. " +
                    "All are in the public domain in the United States. Each work's translator is named beside it. " +
                    "Editors' introductions and the translators' own " +
                    "essays are left out; authors' prefaces and appendices are kept, as are their notes, at the foot " +
                    "of each post.",
            )
            Heading("Built on Marginal Reader")
            Para(
                "The reading experience comes from Marginal Reader, an unofficial app for Marginal Revolution. " +
                    "This app is not affiliated with Marginal Revolution, Standard Ebooks, Project Gutenberg or anyone else.",
            )
            Text(
                "Version ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Para(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
}
