// SPDX-License-Identifier: Apache-2.0
package com.readabook.sync

import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

/** 局域网配对：生成一次性配对码与二维码内容，供 Android 端扫码或手输。 */
object Pairing {

    private val rnd = SecureRandom()

    fun newCode(): String = (0..5).map { rnd.nextInt(10) }.joinToString("")

    /** 只取可路由的 IPv4，跳过回环、docker 与虚拟网卡。 */
    fun localIps(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { runCatching { it.isUp && !it.isLoopback && !it.isVirtual }.getOrDefault(false) }
            .filterNot { ni ->
                val n = ni.name.lowercase()
                n.startsWith("docker") || n.startsWith("veth") || n.startsWith("br-") || n.contains("tun") || n.contains("tap")
            }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { !it.isLoopbackAddress }
            .map { it.hostAddress ?: "" }
            .filter { it.isNotBlank() }
            .distinct()
            // 169.254 是链路本地地址，跨设备多半不可达，排到最后
            .sortedBy { ip ->
                when {
                    ip.startsWith("192.168.") -> 0
                    ip.startsWith("10.") -> 1
                    ip.startsWith("172.16.") || ip.startsWith("172.17.") || ip.startsWith("172.18.") -> 2
                    ip.startsWith("169.254.") -> 4
                    else -> 3
                }
            }
    }.getOrDefault(emptyList())

    /** 二维码内容：自带协议前缀，方便以后扩展成深链。 */
    fun payload(host: String, port: Int, code: String): String = "rab://pair?h=$host&p=$port&c=$code"

    /**
     * 生成二维码点阵。返回 null 表示编码失败（内容过长），调用方回落到纯文本配对码。
     * 用 zxing 的 QRCodeWriter，只取点阵，不依赖其 AWT 渲染，跨平台安全。
     */
    fun qrMatrix(text: String, size: Int = 240): BooleanArray? = runCatching {
        val hints = mapOf<com.google.zxing.EncodeHintType, Any>(
            com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8",
            com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M,
            com.google.zxing.EncodeHintType.MARGIN to 1
        )
        val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size, hints)
        val out = BooleanArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) out[y * matrix.width + x] = matrix[x, y]
        out
    }.getOrNull()
}
