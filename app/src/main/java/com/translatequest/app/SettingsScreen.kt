package com.translatequest.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ============================================================
// === НАСТРОЙКИ (все настройки + логи + поле ввода) ===
// ============================================================
@Composable
fun SettingsContent(
    activity: Activity,
    internalVolume: Float,
    onInternalVolumeChange: (Float) -> Unit,
    playbackSpeed: Float,
    onPlaybackSpeedChange: (Float) -> Unit,
    inputText: String,
    onInputTextChange: (String) -> Unit,
    onTranslate: (String) -> Unit,
    onSpeak: (String) -> Unit,
    isServiceReady: Boolean
) {
    val logs by LogManager.logs.collectAsState()
    val serverIndex by SettingsManager.serverIndex.collectAsState()
    val audioChan by SettingsManager.audioChannel.collectAsState()
    val logsEnabled by SettingsManager.logsEnabled.collectAsState()
    
    val settingsScrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp)
    ) {

        // ===== ВЕРХНЯЯ ЗОНА: САМИ НАСТРОЙКИ (все видны, без скролла) =====
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(settingsScrollState)
        ) {

        // ===== ПОЛЕ ВВОДА И ПЕРЕВОД =====
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(modifier = Modifier.padding(4.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 36.dp)
                        .background(
                            MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(4.dp)
                        )
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline,
                            shape = RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    BasicTextField(
                        value = inputText,
                        onValueChange = onInputTextChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        decorationBox = { innerTextField ->
                            if (inputText.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.input_hint),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            innerTextField()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (inputText.isNotEmpty()) {
                                    onTranslate(inputText)
                                }
                            }
                        )
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { 
                            if (inputText.isNotEmpty()) {
                                onSpeak(inputText)
                            } else {
                                Toast.makeText(activity, activity.getString(R.string.enter_text_toast), Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f).height(36.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary
                        ),
                        enabled = isServiceReady
                    ) {
                        Text(stringResource(R.string.btn_speak), fontSize = 12.sp)
                    }
                    Button(
                        onClick = { 
                            if (inputText.isNotEmpty()) {
                                onTranslate(inputText)
                            } else {
                                Toast.makeText(activity, activity.getString(R.string.enter_text_toast), Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f).height(36.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary
                        ),
                        enabled = isServiceReady
                    ) {
                        Text(stringResource(R.string.btn_translate), fontSize = 12.sp)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // ===== ВЫБОР СЕРВЕРА =====
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            R.string.tts_server_label,
                            if (serverIndex == 0) stringResource(R.string.tts_server_primary) else stringResource(R.string.tts_server_alt)
                        ),
                        fontSize = 13.sp
                    )
                }
                Switch(
                    checked = serverIndex == 1,
                    onCheckedChange = { SettingsManager.setServerIndex(if (it) 1 else 0) },
                    modifier = Modifier.height(40.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // ===== АУДИО-КАНАЛ =====
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            R.string.audio_channel_label,
                            if (audioChan == 0) stringResource(R.string.audio_channel_alarm) else stringResource(R.string.audio_channel_comm)
                        ),
                        fontSize = 13.sp
                    )
                }
                Switch(
                    checked = audioChan == 3,
                    onCheckedChange = { SettingsManager.setAudioChannel(if (it) 3 else 0) },
                    modifier = Modifier.height(40.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // ===== ЗВУК =====
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                // Громкость
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.volume_label, (internalVolume * 100).toInt()),
                            fontSize = 13.sp
                        )
                    }
                    Slider(
                        value = internalVolume,
                        onValueChange = onInternalVolumeChange,
                        modifier = Modifier.width(160.dp),
                        valueRange = 0f..1f,
                        steps = 10
                    )
                }
                
                // Скорость
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.speed_label, playbackSpeed.toString()),
                            fontSize = 13.sp
                        )
                    }
                    Slider(
                        value = playbackSpeed,
                        onValueChange = onPlaybackSpeedChange,
                        modifier = Modifier.width(160.dp),
                        valueRange = 1.1f..2.0f,
                        steps = 9
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // ===== ЛОГИРОВАНИЕ =====
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            R.string.logs_label,
                            if (logsEnabled) stringResource(R.string.logs_enabled) else stringResource(R.string.logs_disabled)
                        ),
                        fontSize = 13.sp
                    )
                }
                Switch(
                    checked = logsEnabled,
                    onCheckedChange = { SettingsManager.setLogsEnabled(it) },
                    modifier = Modifier.height(40.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        } // ===== КОНЕЦ ВЕРХНЕЙ ЗОНЫ НАСТРОЕК =====

        // ===== НИЖНЯЯ ЗОНА: ЛОГИ (отдельный вес и скролл) =====
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.logs_title, logs.size), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                val text = logs.joinToString("\n")
                                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("logs", text)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(activity, activity.getString(R.string.logs_copied), Toast.LENGTH_SHORT).show()
                            },
                            enabled = logs.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { 
                            Text(stringResource(R.string.btn_copy_logs), fontSize = 11.sp) 
                        }
                        TextButton(
                            onClick = { 
                                LogManager.clear()
                                Toast.makeText(activity, activity.getString(R.string.logs_cleared), Toast.LENGTH_SHORT).show()
                            },
                            enabled = logs.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { 
                            Text(stringResource(R.string.btn_clear_logs), fontSize = 11.sp) 
                        }
                    }
                }
                
                if (logs.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .border(0.5.dp, MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp))
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            reverseLayout = true,
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            items(logs.reversed()) { log ->
                                Text(
                                    text = log,
                                    fontSize = 9.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    lineHeight = 11.sp,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = stringResource(R.string.logs_empty),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
        }
        
        Spacer(modifier = Modifier.height(16.dp))
    }
}
