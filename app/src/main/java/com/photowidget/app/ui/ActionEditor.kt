package com.photowidget.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.photowidget.app.data.ActionType
import com.photowidget.app.data.PhotoAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class AppEntry(val packageName: String, val label: String, val icon: ImageBitmap)

private fun launcherApps(context: Context): List<AppEntry> {
    val manager = context.packageManager
    val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return manager.queryIntentActivities(query, 0)
        .distinctBy { it.activityInfo.packageName }
        .filter { it.activityInfo.packageName != context.packageName }
        .map {
            AppEntry(
                it.activityInfo.packageName,
                it.loadLabel(manager).toString(),
                it.loadIcon(manager).toBitmap(96, 96).asImageBitmap(),
            )
        }
        .sortedBy { it.label.lowercase() }
}

/** อ่านเบอร์จากรายชื่อที่ผู้ใช้เลือก (ได้สิทธิ์ชั่วคราวเฉพาะรายการนั้น) */
private fun readContact(context: Context, uri: Uri): PhotoAction? =
    context.contentResolver.query(uri, arrayOf(Phone.NUMBER, Phone.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) PhotoAction(ActionType.DIAL, it.getString(0), it.getString(1) ?: "") else null }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionEditor(action: PhotoAction?, onChange: (PhotoAction?) -> Unit) {
    val context = LocalContext.current
    var picking by rememberSaveable { mutableStateOf(false) }
    var noContacts by remember { mutableStateOf(false) }

    val contact = rememberLauncherForActivityResult(StartActivityForResult()) { result ->
        val picked = result.data?.data?.let { readContact(context, it) }
        if (picked != null) onChange(picked.copy(type = action?.type ?: ActionType.DIAL))
    }

    Text("เมื่อแตะรูปนี้", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = action == null, onClick = { onChange(null) }, label = { Text("ตามวิดเจ็ต") })
        ActionType.entries.forEach { type ->
            FilterChip(
                selected = action?.type == type,
                onClick = {
                    if (action?.type != type) onChange(PhotoAction(type))
                    if (type == ActionType.APP) picking = true
                },
                label = { Text(type.label) },
            )
        }
    }

    when (action?.type) {
        null -> {}
        ActionType.APP -> OutlinedButton(onClick = { picking = true }) {
            Text(action.label.ifEmpty { "เลือกแอป" })
        }
        ActionType.LINK -> OutlinedTextField(
            value = action.value,
            onValueChange = { onChange(action.copy(value = it)) },
            label = { Text("ลิงก์") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        ActionType.DIAL, ActionType.SMS -> {
            OutlinedTextField(
                value = action.value,
                onValueChange = { onChange(action.copy(value = it, label = "")) },
                label = { Text(action.label.ifEmpty { "เบอร์โทร" }) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = {
                noContacts = runCatching {
                    contact.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI))
                }.isFailure
            }) { Text("เลือกจากรายชื่อ") }
            if (noContacts) Text("เครื่องนี้ไม่มีแอปรายชื่อ พิมพ์เบอร์เองได้")
        }
    }

    if (picking) {
        val apps by produceState<List<AppEntry>?>(null) {
            value = withContext(Dispatchers.IO) { launcherApps(context) }
        }
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("เลือกแอป") },
            confirmButton = { TextButton(onClick = { picking = false }) { Text("ปิด") } },
            text = {
                val list = apps
                if (list == null) {
                    CircularProgressIndicator()
                } else {
                    LazyColumn(Modifier.height(360.dp)) {
                        items(list, key = { it.packageName }) { app ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onChange(PhotoAction(ActionType.APP, app.packageName, app.label))
                                        picking = false
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Image(app.icon, null, Modifier.size(40.dp))
                                Text(app.label, Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                }
            },
        )
    }
}
