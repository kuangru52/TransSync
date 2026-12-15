package com.kuangru52.transsync

import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * 沉浸式服务器连接/登录 Compose 界面 (MainScreen.kt)
 *
 * 【作用与功能】：
 * 1:1 复刻添加服务器弹窗造型的登录主界面，包含以下 UI 控件与交互功能：
 * 1. 背景：渲染 Bing 每日精选沉浸式壁纸，并录制到 backdropLayer 供 3D 液态玻璃卡片透射；
 * 2. 顶部 Logo：登录卡片外侧上方放置应用品牌 Logo；
 * 3. 内联 3D 液态玻璃卡片：不触发 Window 覆盖，直接内联渲染带 3D AGSL 折射与高斯模糊的卡片，包含客户端类型切换器 (Transmission / qBittorrent)、备注与圆头像选择、地址、用户名、密码输入框；
 * 4. 底部动作区：左侧集成测试连接按钮与 Loading 进度环，右侧包含保存/登录按钮；
 * 5. 底部版本标识：显示应用名称与当前版本号 (TransSync v4.22)。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MainScreen(
    initialHost: String,
    initialUser: String,
    initialPass: String,
    isLoggingIn: Boolean,
    onLoginClick: (String, String, String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val isInspection = LocalInspectionMode.current
    val density = LocalDensity.current

    var clientTypeInput by remember { mutableStateOf(ServerConfig.CLIENT_TRANSMISSION) }
    var aliasInput by remember { mutableStateOf("家中NAS") }
    var hostInput by remember { mutableStateOf(initialHost) }
    var userInput by remember { mutableStateOf(initialUser) }
    var passInput by remember { mutableStateOf(initialPass) }
    var avatarUriInput by remember { mutableStateOf("") }
    var isPasswordVisible by remember { mutableStateOf(value = false) }
    var isTestingConnection by remember { mutableStateOf(value = false) }

    val avatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        uri?.let { selectedUri ->
            try {
                val inputStream = context.contentResolver.openInputStream(selectedUri)
                if (inputStream != null) {
                    val avatarsDir = java.io.File(context.filesDir, "avatars").apply { if (!exists()) mkdirs() }
                    val destFile = java.io.File(avatarsDir, "avatar_${System.currentTimeMillis()}.png")
                    val outputStream = destFile.outputStream()
                    inputStream.copyTo(outputStream)
                    inputStream.close()
                    outputStream.close()
                    avatarUriInput = destFile.absolutePath
                    Toast.makeText(context, context.getString(R.string.msg_avatar_saved), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                AppLog.e("MainScreen", e)
                Toast.makeText(context, context.getString(R.string.msg_avatar_load_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val graphicsContext = LocalGraphicsContext.current
    val backdropLayer = remember(isInspection) {
        if (!isInspection) {
            try {
                graphicsContext.createGraphicsLayer()
            } catch (_: Exception) { null }
        } else null
    }

    DisposableEffect(isInspection) {
        onDispose {
            if (backdropLayer != null) {
                try {
                    graphicsContext.releaseGraphicsLayer(backdropLayer)
                } catch (_: Exception) {}
            }
        }
    }

    val dialogParams = remember(isDark) { SettingsManager.getDialogGlassParams(context, isDark) }
    val palette = appPalette(isDark)
    val barBgColor = palette.card
    val glassBorderBrush = Brush.linearGradient(
        colors = if (isDark) listOf(Color(0x44FFFFFF), Color(0x0DFFFFFF)) else listOf(Color(0x99FFFFFF), Color(0x33FFFFFF)),
    )

    val accentColor = palette.accent
    val primaryTextColor = palette.textPrimary
    val secondaryTextColor = palette.textSecondary

    val versionName = BuildConfig.VERSION_NAME

    val performTestConnection = {
        val rawUrl = hostInput.trim()
        val u = userInput.trim()
        val p = passInput.trim()
        if (rawUrl.isEmpty()) {
            Toast.makeText(context, context.getString(R.string.msg_enter_server_url), Toast.LENGTH_SHORT).show()
        } else {
            val formattedUrl = formatServerUrl(rawUrl, clientTypeInput)
            isTestingConnection = true

            if (clientTypeInput == ServerConfig.CLIENT_QBITTORRENT) {
                val qbitService = QBittorrentClient.getService(formattedUrl)
                val performTransferCheck = {
                    qbitService.getTransferInfo().enqueue(
                        object : Callback<QbitTransferInfo> {
                            override fun onResponse(call: Call<QbitTransferInfo>, response: Response<QbitTransferInfo>) {
                                isTestingConnection = false
                                if ((response.isSuccessful) || (response.code() == 200)) {
                                    Toast.makeText(context, context.getString(R.string.msg_qbit_connected), Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, context.getString(R.string.msg_connect_failed_code, response.code()), Toast.LENGTH_SHORT).show()
                                }
                            }

                            override fun onFailure(call: Call<QbitTransferInfo>, t: Throwable) {
                                isTestingConnection = false
                                Toast.makeText(context, context.getString(R.string.msg_connect_failed, t.localizedMessage ?: ""), Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }

                if (u.isNotEmpty() || p.isNotEmpty()) {
                    qbitService.login(u, p).enqueue(
                        object : Callback<String> {
                            override fun onResponse(call: Call<String>, response: Response<String>) {
                                if ((response.isSuccessful) || (response.code() == 200)) {
                                    performTransferCheck()
                                } else {
                                    isTestingConnection = false
                                    Toast.makeText(context, context.getString(R.string.msg_qbit_login_failed, response.code()), Toast.LENGTH_SHORT).show()
                                }
                            }

                            override fun onFailure(call: Call<String>, t: Throwable) {
                                isTestingConnection = false
                                Toast.makeText(context, context.getString(R.string.msg_connect_failed, t.localizedMessage ?: ""), Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                } else {
                    performTransferCheck()
                }
            } else {
                val service = TransmissionClient.getService(formattedUrl, u, p)
                service.rpc(formattedUrl, null, RpcRequest("session-get"))
                    .enqueue(
                        object : Callback<RpcResponse<Map<String, Any>>> {
                            override fun onResponse(call: Call<RpcResponse<Map<String, Any>>>, response: Response<RpcResponse<Map<String, Any>>>) {
                                isTestingConnection = false
                                if ((response.isSuccessful) || (response.code() == 409)) {
                                    Toast.makeText(context, context.getString(R.string.msg_transmission_connected), Toast.LENGTH_SHORT).show()
                                } else if (response.code() == 401) {
                                    Toast.makeText(context, context.getString(R.string.msg_transmission_auth_failed), Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, context.getString(R.string.msg_connect_failed_code, response.code()), Toast.LENGTH_SHORT).show()
                                }
                            }

                            override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {
                                isTestingConnection = false
                                Toast.makeText(context, context.getString(R.string.msg_connect_failed, t.localizedMessage ?: ""), Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (!isInspection) {
                    Modifier.drawWithContent {
                        if (backdropLayer != null) {
                            try {
                                backdropLayer.record {
                                    this@drawWithContent.drawContent()
                                }
                            } catch (_: Exception) {}
                        }
                        drawContent()
                    }
                } else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // 1. 沉浸式 Bing 壁纸背景
        WallpaperBackground()

        // 2. 全布局页面 Column：上为 Logo (放置于顶部红圈区域)，中为 3D 液态玻璃内联登录卡片 (红框区域)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(32.dp))

            // A. 顶部 Logo 图标 (圆润 18dp 软圆角 + 柔和阴影)
            Image(
                painter = painterResource(id = R.drawable.logo),
                contentDescription = stringResource(R.string.cd_app_logo),
                modifier = Modifier
                    .size(64.dp)
                    .shadow(6.dp, RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp)),
            )

            Spacer(modifier = Modifier.height(88.dp))

            // B. 中间 3D 液态玻璃登录卡片 (对应红框区域)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, glassBorderBrush, RoundedCornerShape(24.dp))
                    .shadow(12.dp, RoundedCornerShape(24.dp)),
            ) {
                // 1. 底层 3D AGSL 凸透镜折射与高斯模糊渲染层
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(RoundedCornerShape(24.dp))
                        .liquidGlass(
                            params = dialogParams,
                            shape = RoundedCornerShape(24.dp),
                            cornerRadius = 24.dp,
                            tint = barBgColor,
                        ),
                )

                // 2. 顶层 前景输入表单内容
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 客户端类型选择 (Transmission / qBittorrent)
                    Surface(
                        shape = RoundedCornerShape(100.dp),
                        color = palette.chip,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(38.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                onClick = { clientTypeInput = ServerConfig.CLIENT_TRANSMISSION },
                                shape = RoundedCornerShape(100.dp),
                                color = if (clientTypeInput == ServerConfig.CLIENT_TRANSMISSION) accentColor else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Transmission",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (clientTypeInput == ServerConfig.CLIENT_TRANSMISSION) palette.onAccent else palette.textSecondary,
                                    )
                                }
                            }

                            Surface(
                                onClick = { clientTypeInput = ServerConfig.CLIENT_QBITTORRENT },
                                shape = RoundedCornerShape(100.dp),
                                color = if (clientTypeInput == ServerConfig.CLIENT_QBITTORRENT) accentColor else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "qBittorrent",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (clientTypeInput == ServerConfig.CLIENT_QBITTORRENT) palette.onAccent else palette.textSecondary,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // 1. 备注 + 头像选择按键 Row (1:1 复制自添加服务器弹窗)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        OutlinedTextField(
                            value = aliasInput,
                            onValueChange = { aliasInput = it },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            label = { Text(stringResource(R.string.label_alias)) },
                            colors = outlinedFieldColors(palette),
                        )

                        val avatarBitmap = remember(avatarUriInput) {
                            if (avatarUriInput.isNotBlank()) {
                                try {
                                    val file = java.io.File(avatarUriInput)
                                    if (file.exists()) {
                                        android.graphics.BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                                    } else null
                                } catch (_: Exception) { null }
                            } else null
                        }

                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .size(48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (isDark) Color(0xFF16202C) else Color(0xFFF5F7FA),
                                border = BorderStroke(1.5.dp, accentColor),
                                shadowElevation = 2.dp,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .combinedClickable(
                                        onClick = { avatarPickerLauncher.launch("image/*") },
                                        onLongClick = {
                                            if (avatarUriInput.isNotBlank()) {
                                                avatarUriInput = ""
                                                Toast.makeText(context, context.getString(R.string.msg_avatar_reset), Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                    ),
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (avatarBitmap != null) {
                                        Image(
                                            bitmap = avatarBitmap,
                                            contentDescription = stringResource(R.string.cd_server_image),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        Icon(
                                            painter = painterResource(id = R.drawable.ic_image),
                                            contentDescription = stringResource(R.string.cd_pick_photo),
                                            tint = accentColor,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // 2. 服务器 RPC 地址输入框
                    OutlinedTextField(
                        value = hostInput,
                        onValueChange = { hostInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true,
                        label = { Text(stringResource(R.string.label_address)) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next,
                        ),
                        colors = outlinedFieldColors(palette),
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // 3. 用户名输入框
                    OutlinedTextField(
                        value = userInput,
                        onValueChange = { userInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true,
                        label = { Text(stringResource(R.string.label_username)) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Next,
                        ),
                        colors = outlinedFieldColors(palette),
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // 4. 密码输入框
                    OutlinedTextField(
                        value = passInput,
                        onValueChange = { passInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true,
                        label = { Text(stringResource(R.string.label_password)) },
                        visualTransformation = if (isPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                                Icon(
                                    painter = painterResource(id = if (isPasswordVisible) R.drawable.ic_visibility else R.drawable.ic_visibility_off),
                                    contentDescription = stringResource(R.string.cd_toggle_password),
                                    tint = secondaryTextColor,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                onLoginClick(hostInput, userInput, passInput, clientTypeInput)
                            },
                        ),
                        colors = outlinedFieldColors(palette),
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                    // 5. 底部操作按键行：左测试连接，右保存登录
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isLoggingIn || isTestingConnection) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = accentColor,
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }

                            Button(
                                onClick = { performTestConnection() },
                                shape = RoundedCornerShape(100.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = palette.chip),
                                modifier = Modifier.height(36.dp),
                                enabled = !isTestingConnection && !isLoggingIn,
                            ) {
                                Text(
                                    text = if (isTestingConnection) stringResource(R.string.btn_testing) else stringResource(R.string.btn_test_connection),
                                    fontSize = 12.5.sp,
                                    color = primaryTextColor,
                                )
                            }
                        }

                        Button(
                            onClick = { onLoginClick(hostInput, userInput, passInput, clientTypeInput) },
                            enabled = !isLoggingIn && !isTestingConnection,
                            shape = RoundedCornerShape(100.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                            modifier = Modifier.height(36.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.btn_save),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.onAccent,
                            )
                        }
                    }
                }
            }
        }

        // C. 屏幕最底部固定显示醒目版本的版本号
        Text(
            text = "TransSync v$versionName",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = palette.textTertiary,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        )
    }
}

private fun formatServerUrl(inputUrl: String, clientType: String): String {
    var url = inputUrl.trim()
    if ((!url.startsWith("http://")) && (!url.startsWith("https://"))) {
        url = if (url.startsWith("192.168.") || url.startsWith("10.") || url.startsWith("172.") || url.startsWith("127.0.0.1") || url.startsWith("localhost")) {
            "http://$url"
        } else {
            "https://$url"
        }
    }
    return if (clientType == ServerConfig.CLIENT_TRANSMISSION) {
        if (url.endsWith("/transmission/rpc")) url else url.removeSuffix("/") + "/transmission/rpc"
    } else {
        url.removeSuffix("/")
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "登录页 - 浅色模式", showBackground = true)
@Composable
fun MainScreen_Light_Preview() {
    MaterialTheme {
        MainScreen(
            initialHost = "https://192.168.1.100:9091",
            initialUser = "admin",
            initialPass = "password",
            isLoggingIn = false,
            onLoginClick = { _, _, _, _ -> },
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "登录页 - 登录中状态", showBackground = true)
@Composable
fun MainScreen_LoggingIn_Preview() {
    MaterialTheme {
        MainScreen(
            initialHost = "https://192.168.1.100:9091",
            initialUser = "admin",
            initialPass = "password",
            isLoggingIn = true,
            onLoginClick = { _, _, _, _ -> },
        )
    }
}
