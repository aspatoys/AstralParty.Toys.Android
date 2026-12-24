package com.hiynet.aspatoys.data.market

import com.hiynet.aspatoys.data.mods.ModPlatforms

/** Forge 资源市场类型条目（`/api/resource-types`）。 */
data class ResourceTypeItem(
    val type: String = "",
    val displayName: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val maxPackageBytes: Long = 0,
    val maxFiles: Int = 0,
)

data class ResourcePreview(
    val sha256: String = "",
    val url: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val caption: String = "",
)

data class ResourceCredit(
    val role: String = "",
    val name: String = "",
    val url: String = "",
    val note: String = "",
)

data class ResourceSummary(
    val id: String = "",
    val type: String = "",
    val typeName: String = "",
    val name: String = "",
    val summary: String = "",
    val author: String = "",
    val tags: List<String> = emptyList(),
    val contentRating: String = "general",
    val coverUrl: String? = null,
    val previewCount: Int = 0,
    val latestVersion: String = "",
    val gameVersion: String = "",
    val platforms: List<String> = emptyList(),
    val sizeBytes: Long = 0,
    val fileCount: Int = 0,
    val hosted: Boolean = false,
    val sha256: String = "",
    val downloadUrl: String = "",
    val updatedAt: String = "",
    val downloads: Long = 0,
    val featured: Boolean = false,
) {
    val platformBadge: String? get() = ModPlatforms.badge(platforms)
}

data class ResourcePage(
    val apiVersion: Int = 0,
    val generatedAt: String = "",
    val total: Int = 0,
    val page: Int = 1,
    val pageSize: Int = 24,
    val tags: List<String> = emptyList(),
    val types: List<ResourceTypeItem> = emptyList(),
    val items: List<ResourceSummary> = emptyList(),
)

data class ResourceVersion(
    val version: String = "",
    val downloadUrl: String = "",
    val sourceUrl: String = "",
    val hosted: Boolean = false,
    val sha256: String = "",
    val sizeBytes: Long = 0,
    val unpackedBytes: Long = 0,
    val fileCount: Int = 0,
    val gameVersion: String = "",
    val platforms: List<String> = emptyList(),
    val modDependencies: List<MarketDependency> = emptyList(),
    val resourceDependencies: List<MarketDependency> = emptyList(),
    val changelog: String = "",
    val publishedAt: String = "",
    val verifiedAt: String = "",
    val downloads: Long = 0,
) {
    val platformBadge: String? get() = ModPlatforms.badge(platforms)
}

data class ResourceDetail(
    val id: String = "",
    val type: String = "",
    val typeName: String = "",
    val name: String = "",
    val summary: String = "",
    val description: String = "",
    val author: String = "",
    val tags: List<String> = emptyList(),
    val contentRating: String = "general",
    val repositoryUrl: String = "",
    val license: String = "",
    val licenseText: String = "",
    val readme: String = "",
    val credits: List<ResourceCredit> = emptyList(),
    val coverUrl: String? = null,
    val previews: List<ResourcePreview> = emptyList(),
    val featured: Boolean = false,
    val createdAt: String = "",
    val updatedAt: String = "",
    val latestVersion: String = "",
    val downloads: Long = 0,
    val versions: List<ResourceVersion> = emptyList(),
)

/** 已安装的资源市场记录（存于 `<loaderRoot>/data/workshop-resources.json`，与桌面版一致）。 */
data class InstalledResourceRecord(
    val id: String,
    val type: String,
    val version: String,
    val targetId: String,
    val name: String,
    val sha256: String = "",
    val installedAt: String = "",
)

data class ResourceListItem(
    val summary: ResourceSummary,
    val installedVersion: String = "",
) {
    val installed: Boolean get() = installedVersion.isNotEmpty()

    /** 最新版只声明支持 Windows：照样能装，界面上标出来。 */
    val windowsOnly: Boolean get() = ModPlatforms.windowsOnly(summary.platforms)
    val updatable: Boolean
        get() = installed && summary.latestVersion.isNotEmpty() &&
            com.hiynet.aspatoys.data.mods.SdkVersions.compare(summary.latestVersion, installedVersion) > 0
}
