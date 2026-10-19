package org.maeneko.senawg.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.maeneko.senawg.ImportResult
import org.maeneko.senawg.R
import org.maeneko.senawg.ui.components.ImportPreview
import org.maeneko.senawg.ui.components.KeyField
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconImage
import org.maeneko.senawg.ui.components.previewOf
import org.maeneko.senawg.ui.theme.sen

private const val TOAST_MS = 1600L
private const val LEAVE_MS = 300L

private enum class Phase { Input, Saving, Done, Leaving }

/** First run: one field for the first key; «Далее» appears once the key parses. */
@Composable
fun WelcomeScreen(onImport: (String, String?) -> ImportResult, hold: (Boolean) -> Unit) {
    var link by rememberSaveable { mutableStateOf("") }
    var fileName by rememberSaveable { mutableStateOf<String?>(null) }
    var phase by remember { mutableStateOf(Phase.Input) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val valid = remember(link, fileName) { previewOf(link, fileName) is ImportPreview.Ok }

    LaunchedEffect(phase) {
        when (phase) {
            Phase.Done -> { delay(TOAST_MS); phase = Phase.Leaving }
            Phase.Leaving -> { delay(LEAVE_MS); hold(false) }
            else -> Unit
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(96.dp).clip(RoundedCornerShape(22.dp)))
            Spacer(Modifier.height(24.dp))
            Text("Приветствую вас!", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                if (valid) "Ваш первый сервер:" else "Вставьте ваш первый ключ:",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.sen.onSurfaceMuted,
            )
            Spacer(Modifier.height(16.dp))
            KeyField(link, { link = it; saveError = null }, fileName, { fileName = it }, locked = phase != Phase.Input)
            saveError?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(16.dp))
            AnimatedVisibility(phase == Phase.Done || phase == Phase.Leaving, enter = fadeIn(), exit = fadeOut()) {
                Row(Modifier.padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SenIconImage(SenIcon.Check, size = 18.dp, tint = MaterialTheme.sen.okFg)
                    Text("Приятного пользования! :З", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.sen.okFg)
                }
            }
            if (valid) {
                SenButton(
                    if (phase == Phase.Saving) "Добавляю…" else "Далее",
                    onClick = {
                        phase = Phase.Saving
                        hold(true) // the screen must outlive the moment the list stops being empty, or the note is never seen
                        when (val r = onImport(link, fileName)) {
                            is ImportResult.Ok -> phase = Phase.Done
                            is ImportResult.Failed -> { saveError = r.error; phase = Phase.Input; hold(false) }
                        }
                    },
                    block = true,
                    enabled = phase == Phase.Input,
                )
            }
        }
    }
}
