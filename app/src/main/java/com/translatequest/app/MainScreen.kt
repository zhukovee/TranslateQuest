package com.translatequest.app

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ============================================================
// === UI С ВКЛАДКАМИ ===
// ============================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreenWithTabs(
    onStart: () -> Unit,
    onStop: () -> Unit,
    onTranslate: (String) -> Unit,
    onSpeak: (String) -> Unit,
    modelInstaller: ModelInstaller,
    activity: Activity,
    isServiceReady: Boolean,
    internalVolume: Float,
    onInternalVolumeChange: (Float) -> Unit,
    isCapturing: Boolean,
    playbackSpeed: Float,
    onPlaybackSpeedChange: (Float) -> Unit,
    modelInstalled: Boolean,
    onModelInstalledChange: (Boolean) -> Unit
) {
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var inputText by rememberSaveable { mutableStateOf("Hello, how are you?") }
    val tabs = listOf(stringResource(R.string.tab_main), stringResource(R.string.tab_settings))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(4.dp)
    ) {
        // ===== ВКЛАДКИ =====
        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.height(50.dp)
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = { 
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (index == 0) {
                                Icon(Icons.Default.Home, contentDescription = null, modifier = Modifier.size(14.dp))
                            } else {
                                Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(14.dp))
                            }
                            Text(title, fontSize = 14.sp)
                        }
                    },
                    modifier = Modifier.height(50.dp)
                )
            }
        }

        when (selectedTab) {
            0 -> MainContent(
                onStart = onStart,
                onStop = onStop,
                modelInstaller = modelInstaller,
                activity = activity,
                isServiceReady = isServiceReady,
                isCapturing = isCapturing,
                modelInstalled = modelInstalled,
                onModelInstalledChange = onModelInstalledChange
            )
            1 -> SettingsContent(
                activity = activity,
                internalVolume = internalVolume,
                onInternalVolumeChange = onInternalVolumeChange,
                playbackSpeed = playbackSpeed,
                onPlaybackSpeedChange = onPlaybackSpeedChange,
                inputText = inputText,
                onInputTextChange = { inputText = it },
                onTranslate = onTranslate,
                onSpeak = onSpeak,
                isServiceReady = isServiceReady
            )
        }
    }
}

// ============================================================
// === ОСНОВНОЙ ЭКРАН ===
// ============================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainContent(
    onStart: () -> Unit,
    onStop: () -> Unit,
    modelInstaller: ModelInstaller,
    activity: Activity,
    isServiceReady: Boolean,
    isCapturing: Boolean,
    modelInstalled: Boolean,
    onModelInstalledChange: (Boolean) -> Unit
) {
    val pairs = MainViewModel.pairs
    val partialText = MainViewModel.partialText

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 4.dp)
    ) {
        // ===== КНОПКА СТАРТ/СТОП =====
        val btnLabel = when {
            isCapturing -> stringResource(R.string.btn_stop)
            !isServiceReady -> stringResource(R.string.btn_init)
            else -> stringResource(R.string.btn_start)
        }
        val btnColor = when {
            isCapturing -> MaterialTheme.colorScheme.error
            !isServiceReady -> MaterialTheme.colorScheme.surfaceVariant
            else -> MaterialTheme.colorScheme.primary
        }

        Spacer(modifier = Modifier.height(6.dp))

        Button(
            onClick = {
                if (!isCapturing) {
                    onStart()
                } else {
                    onStop()
                }
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = btnColor
            ),
            modifier = Modifier.fillMaxWidth().height(42.dp),
            enabled = isServiceReady || isCapturing
        ) {
            Text(btnLabel, fontSize = 14.sp)
        }

        Spacer(modifier = Modifier.height(6.dp))

        // ===== VOSK =====
        if (!modelInstalled) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    Text(stringResource(R.string.model_missing), fontSize = 12.sp, color = MaterialTheme.colorScheme.onErrorContainer)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                LogManager.addLog("🌐 Запуск скачивания модели Vosk...")
                                Toast.makeText(activity, activity.getString(R.string.downloading_model), Toast.LENGTH_SHORT).show()
                                val downloader = ModelDownloader(activity)
                                downloader.downloadModel { success, message ->
                                    activity.runOnUiThread {
                                        if (success) {
                                            Toast.makeText(activity, activity.getString(R.string.model_downloaded), Toast.LENGTH_LONG).show()
                                            LogManager.addLog("✅ Модель Vosk скачана")
                                            onModelInstalledChange(true)
                                        } else {
                                            Toast.makeText(activity, activity.getString(R.string.error_message, message), Toast.LENGTH_LONG).show()
                                            LogManager.addLog("❌ Ошибка: $message")
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) {
                            Text(stringResource(R.string.btn_download_model), fontSize = 11.sp)
                        }
                        Button(
                            onClick = {
                                LogManager.addLog("📂 Выбор ZIP...")
                                modelInstaller.selectZipFile(activity)
                            },
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) {
                            Text(stringResource(R.string.btn_install_zip), fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        // ===== ПРОМЕЖУТОЧНЫЙ ТЕКСТ =====
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            )
        ) {
            Text(
                text = partialText.ifEmpty { "" },
                modifier = Modifier.padding(8.dp),
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (partialText.isNotEmpty()) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // ===== ИСТОРИЯ =====
        Text(stringResource(R.string.history_title, pairs.size), fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))

        LazyColumn(
            modifier = Modifier.weight(1f).padding(vertical = 2.dp),
            reverseLayout = true
        ) {
            items(pairs.reversed()) { (original, translated) ->
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        Card(
                            modifier = Modifier
                                .widthIn(max = 260.dp)
                                .clip(RoundedCornerShape(12.dp, 12.dp, 12.dp, 4.dp)),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Text(
                                text = original,
                                modifier = Modifier.padding(8.dp),
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(2.dp))
                    
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Card(
                            modifier = Modifier
                                .widthIn(max = 260.dp)
                                .clip(RoundedCornerShape(12.dp, 12.dp, 4.dp, 12.dp)),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        ) {
                            Text(
                                text = translated,
                                modifier = Modifier.padding(8.dp),
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }
    }
}
