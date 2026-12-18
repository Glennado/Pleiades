package com.dormsign.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dormsign.app.ui.theme.LocalIsMonoLineTheme

@Composable
fun DisclaimerScreen(
    isReadOnly: Boolean = false,
    onAccept: () -> Unit,
    onExit: () -> Unit
) {
    val isMono = LocalIsMonoLineTheme.current
    val buttonShape = if (isMono) RoundedCornerShape(4.dp) else RoundedCornerShape(28.dp)

    BackHandler(enabled = true) {
        if (isReadOnly) onAccept() else onExit()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp)
        ) {
            Text(
                text = "欢迎使用 Pleiades",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 16.dp)
            )

            if (isMono) {
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                Spacer(Modifier.height(14.dp))
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Pleiades 是一个用于超星学习通与校园教务服务的非官方开源辅助应用（作者：Glennado），使用本应用前请您仔细阅读以下内容：",
                    style = MaterialTheme.typography.bodyLarge,
                    lineHeight = 25.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = "Pleiades 仅作为技术交流与学习研究使用，通过本项目加深客户端开发、网络协议解析、本地加密存储与端侧推理等方面知识的理解。请勿将此项目用作任何商业用途，任何使用项目中功能或代码进行的违法违规行为均与作者本人无关，作者不承担任何因使用本应用而导致的直接或间接责任。",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 26.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Text(
                    text = "Pleiades 根据 GNU AGPL-3.0 协议进行开源，并采用纯本地零后端架构。应用本身不架设任何业务服务器，不会收集、统计或公开您的账号、密码、课表、成绩或人脸照片；您的所有凭据均保存在本机并通过 Android Keystore 加密，仅在执行对应功能时直连目标官方服务。",
                    style = MaterialTheme.typography.bodyLarge,
                    lineHeight = 25.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "第三方组件与外部通信清单：",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Text(
                        text = "1. 环信即时通讯 SDK（Hyphenate Chat）\n" +
                            "服务类型：课堂签到实时消息监听（仅在手动开启「环信 IM 实时推送」时启用）\n" +
                            "通信对象：超星学习通官方 IM 通道",
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 22.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "2. Google ML Kit 条码识别 / ONNX Runtime\n" +
                            "服务类型：签到二维码、图书 ISBN 扫描与滑块验证码端侧识别\n" +
                            "数据处理：纯离线在本地设备完成运算，不向第三方服务器上传图像",
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 22.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "3. 官方接口与可选自定义 AI 接口\n" +
                            "直连端点：超星学习通官方接口、学校统一身份认证 / 教务 / 图书馆系统；若用户自行配置 AI 成绩分析 API Key，则仅直连用户指定的模型服务地址。",
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 22.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(8.dp))
            }

            if (isMono) {
                HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
            }
            Spacer(Modifier.height(14.dp))

            if (isReadOnly) {
                Button(
                    onClick = onAccept,
                    shape = buttonShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("我已阅读并关闭", fontWeight = FontWeight.SemiBold)
                }
            } else {
                OutlinedButton(
                    onClick = onAccept,
                    shape = buttonShape,
                    border = BorderStroke(
                        width = if (isMono) 1.25.dp else 1.dp,
                        color = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(
                        text = "允许协议并进入应用",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(Modifier.height(10.dp))

                Button(
                    onClick = onExit,
                    shape = buttonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isMono) Color(0xFFC81E1E) else Color(0xFFD32F2F),
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(
                        text = "退出应用",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
