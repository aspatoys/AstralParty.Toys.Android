package com.hiynet.aspatoys.data.settings

import java.io.File

/**
 * 应用自己占的、随时可以清掉的空间。
 *
 * 只算三类：下次要用时会重新下载或重新生成。方案、内容包工程、背景这些用户自己的东西在别的目录里，
 * 不在这里出现；游戏目录也不碰。
 */
enum class StorageKind(val title: String, val note: String) {
    IMAGES("图片缓存", "市场封面、预览图和贴纸。清掉后浏览时重新下载。"),
    PACKAGES("下载的模组包", "已经装好的模组不受影响。"),
    TEMPORARY("临时文件", "更新包、诊断日志和制作时的中间文件。"),
}

class StorageUsage(
    private val cacheDir: File,
    private val imageDirs: List<File>,
    private val downloadsDir: File,
    /** 下载目录是应用自己的默认目录。用户换到别处时，那里可能有别人的 zip，只清自己的续传残片。 */
    private val ownsDownloads: Boolean,
    private val now: () -> Long = System::currentTimeMillis,
) {

    fun sizeOf(kind: StorageKind): Long = files(kind).sumOf { it.length() }

    /** 删掉这一类，返回腾出来的字节数。删不掉的跳过。 */
    fun clear(kind: StorageKind): Long {
        val freed = files(kind).sumOf { file -> file.length().takeIf { file.delete() } ?: 0L }
        roots(kind).forEach(::removeEmptyFolders)
        return freed
    }

    private fun roots(kind: StorageKind): List<File> = when (kind) {
        StorageKind.IMAGES -> imageDirs
        StorageKind.PACKAGES -> listOf(downloadsDir)
        StorageKind.TEMPORARY -> listOf(cacheDir)
    }

    private fun files(kind: StorageKind): List<File> = when (kind) {
        StorageKind.IMAGES -> imageDirs.flatMap(::all)
        StorageKind.PACKAGES -> settled(
            (if (ownsDownloads) downloadsDir.listFiles().orEmpty().filter { it.isFile && it.extension.equals("zip", ignoreCase = true) } else emptyList()) +
                File(downloadsDir, ".resume").listFiles().orEmpty().filter { it.isFile && (it.name.endsWith(".part") || it.name.endsWith(".part.json")) },
        )
        StorageKind.TEMPORARY -> settled(all(cacheDir).filterNot { file -> (imageDirs + downloadsDir).any { file.startsWith(it) } })
    }

    /** 十分钟内动过的文件可能正在用（下载到一半、正在转码），留着。 */
    private fun settled(files: List<File>): List<File> = (now() - 10 * 60_000L).let { before -> files.filter { it.lastModified() < before } }

    private fun all(root: File): List<File> = root.walkTopDown().onFail { _, _ -> }.filter { it.isFile }.toList()

    private fun removeEmptyFolders(root: File) {
        if (root == downloadsDir) return
        root.walkBottomUp().filter { it != root && it.isDirectory }.forEach { it.delete() }
    }
}
