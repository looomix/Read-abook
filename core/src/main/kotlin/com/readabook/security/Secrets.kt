// SPDX-License-Identifier: Apache-2.0
package com.readabook.security

import com.readabook.model.Settings
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 凭据静态加密（路线图 #29）。
 * 密钥文件与应用数据目录同生命周期、仅当前用户可读；数据库里不再出现明文口令。
 * 旧版本已存的明文仍可读取（decrypt 遇到非 ENC1 前缀原样返回），保存时自动升级为密文。
 */
object Secrets {
    private const val PREFIX = "ENC1:"
    private const val KEY_NAME = ".vault"

    private fun keyFile(dir: File): File = File(dir, KEY_NAME).apply {
        if (!exists()) {
            parentFile.mkdirs()
            val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
            writeBytes(key)
            runCatching {
                java.nio.file.Files.setPosixFilePermissions(
                    toPath(),
                    setOf(
                        java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                        java.nio.file.attribute.PosixFilePermission.OWNER_WRITE
                    )
                )
            }
        }
    }

    private fun key(dir: File): SecretKeySpec = SecretKeySpec(keyFile(dir).readBytes(), "AES")

    fun encrypt(dir: File, plain: String): String {
        if (plain.isBlank() || plain.startsWith(PREFIX)) return plain
        return runCatching {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(dir), GCMParameterSpec(128, iv))
            PREFIX + Base64.getEncoder().encodeToString(iv + cipher.doFinal(plain.toByteArray()))
        }.getOrDefault(plain)
    }

    fun decrypt(dir: File, raw: String): String {
        if (!raw.startsWith(PREFIX)) return raw
        return runCatching {
            val all = Base64.getDecoder().decode(raw.removePrefix(PREFIX))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(dir), GCMParameterSpec(128, all.copyOfRange(0, 12)))
            String(cipher.doFinal(all.copyOfRange(12, all.size)))
        }.getOrDefault("")
    }

    fun protect(dir: File, s: Settings): Settings = s.copy(
        webdavPass = encrypt(dir, s.webdavPass),
        aiApiKey = encrypt(dir, s.aiApiKey),
        syncEncryptPass = encrypt(dir, s.syncEncryptPass)
    )

    fun reveal(dir: File, s: Settings): Settings = s.copy(
        webdavPass = decrypt(dir, s.webdavPass),
        aiApiKey = decrypt(dir, s.aiApiKey),
        syncEncryptPass = decrypt(dir, s.syncEncryptPass)
    )

    fun mask(value: String): String = when {
        value.isBlank() -> ""
        value.length <= 4 -> "••••"
        else -> value.take(2) + "••••" + value.takeLast(2)
    }
}
