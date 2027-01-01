package com.abyss.tools.publisher

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.abyss.tools.publisher.data.ImageCompress
import com.abyss.tools.publisher.data.PublishDraft
import com.abyss.tools.publisher.data.PublisherRepository
import com.abyss.tools.publisher.data.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 作者公告发布器：写公告（文字 / 配图 / 附件）→ 一键原子 commit 到内容仓 → 触发主 App 展示。 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val tokenStore = TokenStore(this)
        setContent {
            MaterialTheme {
                PublisherApp(tokenStore)
            }
        }
    }
}

private data class PickedImage(val name: String, val bytes: ByteArray)
private data class PickedFile(val name: String, val bytes: ByteArray)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PublisherApp(tokenStore: TokenStore) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { PublisherRepository() }

    var token by remember { mutableStateOf("") }
    val hasSavedToken = remember { tokenStore.load() != null }
    var repoName by remember { mutableStateOf("abyss-tool/Abyss-Announcements") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var minVersion by remember { mutableStateOf("") }
    var images by remember { mutableStateOf(listOf<PickedImage>()) }
    var files by remember { mutableStateOf(listOf<PickedFile>()) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var showToken by remember { mutableStateOf(false) }

    fun readBytes(uri: Uri): ByteArray? = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
    fun readName(uri: Uri): String = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
    } ?: uri.lastPathSegment ?: "file"

    // 读取 / 解码 / 压缩全部在 IO 线程（#1：主线程 ANR / OOM）；单文件 > 20MB 拒绝
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(9)) { uris ->
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                uris.mapNotNull { u ->
                    try {
                        readBytes(u)?.let { PickedImage(readName(u), ImageCompress.compress(it)) }
                    } catch (e: Exception) {
                        error = "配图处理失败：${e.message}"
                        null
                    }
                }
            }
            images = images + picked
        }
    }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                uris.mapNotNull { u ->
                    try {
                        val bytes = readBytes(u) ?: return@mapNotNull null
                        if (bytes.size > 20 * 1024 * 1024) {
                            error = "附件超过 20MB：${readName(u)}"
                            null
                        } else {
                            PickedFile(readName(u), bytes)
                        }
                    } catch (e: Exception) {
                        error = "附件读取失败：${e.message}"
                        null
                    }
                }
            }
            files = files + picked
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("作者公告发布器") },
                actions = {
                    IconButton(onClick = { showToken = true }) { Icon(Icons.Outlined.Key, contentDescription = "设置 GitHub 令牌") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "公告会以单个原子 commit 推送到内容仓 index.json，主 App 升级后首启先展示公告，再展示更新日志",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("公告标题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("公告正文（支持换行，主 App 按纯文本展示）") },
                minLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = minVersion,
                onValueChange = { minVersion = it },
                label = { Text("仅向不低于此版本展示（留空 = 全部）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = repoName,
                onValueChange = { repoName = it },
                label = { Text("内容仓（owner/repo）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { imagePicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Outlined.Image, contentDescription = null)
                    Spacer(Modifier.size(6.dp))
                    Text("配图 ${images.size}")
                }
                Button(onClick = { filePicker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Outlined.AttachFile, contentDescription = null)
                    Spacer(Modifier.size(6.dp))
                    Text("附件 ${files.size}")
                }
            }
            if (images.isNotEmpty()) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    images.forEachIndexed { i, img ->
                        InputChip(selected = false, onClick = { images = images.filterIndexed { idx, _ -> idx != i } }, label = { Text(img.name.take(18)) })
                    }
                }
            }
            if (files.isNotEmpty()) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    files.forEachIndexed { i, f ->
                        InputChip(selected = false, onClick = { files = files.filterIndexed { idx, _ -> idx != i } }, label = { Text("${f.name.take(18)}（${f.bytes.size / 1024} KB）") })
                    }
                }
            }
            Button(
                enabled = !busy && title.isNotBlank() && body.isNotBlank() && (token.isNotBlank() || hasSavedToken),
                onClick = {
                    val pat = token.ifBlank { tokenStore.load().orEmpty() }
                    busy = true
                    error = null
                    result = null
                    scope.launch {
                        try {
                            val r = withContext(Dispatchers.IO) {
                                repo.publish(
                                    draft = PublishDraft(title, body, minVersion, images.map { it.bytes }, files.map { it.name to it.bytes }),
                                    token = pat,
                                    repo = repoName,
                                    branch = "main",
                                    onProgress = { progress = it },
                                )
                            }
                            result = r.commitUrl
                        } catch (e: Exception) {
                            error = e.message ?: e.javaClass.simpleName
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(8.dp))
                    Text(progress.ifBlank { "发布中…" })
                } else {
                    Icon(Icons.Outlined.Send, contentDescription = null)
                    Spacer(Modifier.size(6.dp))
                    Text("一键发布")
                }
            }
            result?.let { url ->
                AlertDialog(
                    onDismissRequest = { result = null },
                    title = { Text("发布成功") },
                    text = { Text("已推送到 $repoName：\n$url") },
                    confirmButton = { TextButton(onClick = { result = null }) { Text("好的") } },
                )
            }
            error?.let {
                Text(text = "发布失败：$it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (showToken) {
        AlertDialog(
            onDismissRequest = { showToken = false },
            title = { Text("GitHub 令牌") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("需要一个对内容仓有写权限的 PAT（classic: repo / fine-grained: Contents 读写），仅保存在本机 Keystore 加密存储")
                    if (hasSavedToken) Text("已保存令牌；留空则继续使用已保存的令牌", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        label = { Text("输入新的 PAT（不回显已保存令牌）") },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { tokenStore.save(token.trim()); showToken = false }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { tokenStore.clear(); token = ""; showToken = false }) { Text("清除") } },
        )
    }
}
