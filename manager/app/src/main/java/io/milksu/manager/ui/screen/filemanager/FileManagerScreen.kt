package io.milksu.manager.ui.screen.filemanager

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.milksu.manager.ui.webui.manager.TerminalSession

/**
 * MT-style built-in file manager: browse the whole filesystem, edit text and execute files with
 * root, from a single screen accessible in Settings.
 */
@Composable
fun FileManagerScreen(onBack: () -> Unit) {
    var currentPath by rememberSaveable { mutableStateOf("/") }
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) } // path to content
    var execPath by remember { mutableStateOf<String?>(null) }
    var execText by remember { mutableStateOf("") }
    var execInput by remember { mutableStateOf("") }
    var execFinished by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var jumpPath by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<FileEntry?>(null) }
    var pendingNew by remember { mutableStateOf<String?>(null) } // "dir" or "file"
    val execScrollState = rememberScrollState()

    DisposableEffect(Unit) {
        onDispose { if (TerminalSession.alive()) TerminalSession.stop() }
    }
    val scope = rememberCoroutineScope()

    fun reload() {
        scope.launch {
            loading = true
            FileManagerUtils.list(currentPath).onSuccess { entries = it }
                .onFailure { error = it.message }
            loading = false
        }
    }

    LaunchedEffect(currentPath) { reload() }

    fun executeInteractively(path: String, useRoot: Boolean) {
        val started = TerminalSession.startFile(path, useRoot)
        if (started) {
            execPath = path
            execText = "[${if (useRoot) "Root" else "普通"} Shell 已启动]\n"
            execInput = ""
            execFinished = false
            editing = null
        } else {
            error = "启动失败：检查文件路径、执行权限${if (useRoot) "和 Root 授权" else "及普通用户读取权限"}。"
        }
    }

    LaunchedEffect(execPath) {
        val activePath = execPath ?: return@LaunchedEffect
        while (execPath == activePath && TerminalSession.alive()) {
            val chunk = withContext(Dispatchers.IO) { TerminalSession.read() }
            if (chunk.isNotEmpty()) {
                execText = (execText + chunk).takeLast(400_000)
            }
            delay(150)
        }
        if (execPath == activePath) {
            val tail = withContext(Dispatchers.IO) { TerminalSession.read() }
            if (tail.isNotEmpty()) execText = (execText + tail).takeLast(400_000)
            execFinished = true
        }
    }

    LaunchedEffect(execText) {
        execScrollState.scrollTo(execScrollState.maxValue)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("文件管理器", fontSize = 16.sp, maxLines = 1)
                        Text(
                            currentPath,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "back") }
                },
                actions = {
                    IconButton(onClick = { currentPath = FileManagerUtils.parentOf(currentPath) }) {
                        Icon(Icons.Filled.ArrowUpward, "up")
                    }
                    IconButton(onClick = { currentPath = "/" }) { Icon(Icons.Filled.Home, "root") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = jumpPath,
                    onValueChange = { jumpPath = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("/data/adb/modules") },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    currentPath = jumpPath.trim().ifEmpty { "/" }
                    jumpPath = ""
                }) { Text("跳转") }
            }
            Spacer(Modifier.height(8.dp))
            Row {
                Button(
                    onClick = { pendingNew = "dir" },
                    modifier = Modifier.weight(1f),
                ) { Icon(Icons.Filled.CreateNewFolder, null); Spacer(Modifier.width(6.dp)); Text("新建文件夹") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { pendingNew = "file" },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) { Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null); Spacer(Modifier.width(6.dp)); Text("新建文件") }
            }
            Spacer(Modifier.height(8.dp))

            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(entries, key = { it.name }) { entry ->
                        FileRow(
                            entry = entry,
                            onClick = {
                                val path = FileManagerUtils.joinPath(currentPath, entry.name)
                                if (entry.isDirectory) currentPath = path
                                else scope.launch {
                                    FileManagerUtils.read(path).onSuccess { content ->
                                        if (content == "__IS_DIR__") currentPath = path
                                        else editing = path to content
                                    }.onFailure { error = it.message }
                                }
                            },
                            onLongClick = { pendingDelete = entry },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                    }
                }
            }
        }
    }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("错误") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("确定") } },
        )
    }

    editing?.let { (path, content) ->
        var text by remember(path) { mutableStateOf(content) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(path, fontSize = 13.sp, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        FileManagerUtils.write(path, text).onSuccess { editing = null }
                            .onFailure { error = it.message }
                    }
                }) { Text("保存") }
            },
            dismissButton = {
                Column(horizontalAlignment = Alignment.End) {
                    Row {
                        TextButton(onClick = {
                            executeInteractively(path, useRoot = true)
                        }) { Text("Root执行（交互）") }
                        TextButton(onClick = {
                            executeInteractively(path, useRoot = false)
                        }) { Text("普通执行") }
                    }
                    TextButton(onClick = { editing = null }) { Text("取消") }
                }
            },
        )
    }

    execPath?.let { path ->
        AlertDialog(
            onDismissRequest = {
                TerminalSession.stop()
                execPath = null
                execFinished = false
            },
            title = { Text(if (execFinished) "执行会话已结束" else "交互执行：$path", fontSize = 14.sp) },
            text = {
                Column(Modifier.height(360.dp)) {
                    Text(
                        execText.ifBlank { "(等待输出…)" },
                        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(execScrollState),
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = execInput,
                        onValueChange = { execInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("菜单选项 / 后续输入") },
                        singleLine = true,
                    )
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = {
                            if (TerminalSession.write(execInput)) execInput = ""
                            else error = "输入失败：Shell 已退出或被防格机保护拦截。"
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("发送输入") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    TerminalSession.stop()
                    execPath = null
                    execFinished = false
                }) { Text("结束执行") }
            },
        )
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除 ${entry.name}?") },
            text = { Text("将执行 rm -rf，不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    val path = FileManagerUtils.joinPath(currentPath, entry.name)
                    scope.launch {
                        FileManagerUtils.delete(path).onSuccess { reload() }.onFailure { error = it.message }
                    }
                    pendingDelete = null
                }) { Text("删除", color = Color(0xFFE5484D)) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }

    pendingNew?.let { kind ->
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pendingNew = null },
            title = { Text(if (kind == "dir") "新建文件夹" else "新建文件") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) {
                        val path = FileManagerUtils.joinPath(currentPath, name)
                        scope.launch {
                            (if (kind == "dir") FileManagerUtils.mkdir(path) else FileManagerUtils.createFile(path))
                                .onSuccess { reload() }.onFailure { error = it.message }
                        }
                    }
                    pendingNew = null
                }) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { pendingNew = null }) { Text("取消") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(entry: FileEntry, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
            contentDescription = null,
            tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            Text(
                "${entry.permissions}  ${formatSize(entry.size)}  ${entry.modified}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun formatSize(size: Long?): String = when {
    size == null -> "-"
    size < 1024 -> "$size B"
    size < 1024 * 1024 -> "%.1f K".format(size / 1024f)
    size < 1024L * 1024 * 1024 -> "%.1f M".format(size / 1024f / 1024f)
    else -> "%.1f G".format(size / 1024f / 1024f / 1024f)
}
