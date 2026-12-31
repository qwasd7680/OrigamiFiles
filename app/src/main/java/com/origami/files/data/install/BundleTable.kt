@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.origami.files.data.install

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber

/** Relevant fields of bundletool's commands.proto and targeting.proto. Paths are ZIP keys only. */
@Serializable
internal data class BundleTable(
    @ProtoNumber(1) val variants: List<Variant> = emptyList(),
    @ProtoNumber(3) val assets: List<AssetSet> = emptyList(),
) {
    @Serializable
    data class Variant(
        @ProtoNumber(1) val target: VariantTarget = VariantTarget(),
        @ProtoNumber(2) val modules: List<Module> = emptyList(),
        @ProtoNumber(3) val number: Int = 0,
    )

    @Serializable
    data class Module(
        @ProtoNumber(1) val metadata: ModuleMetadata = ModuleMetadata(),
        @ProtoNumber(2) val apks: List<Apk> = emptyList(),
    )

    @Serializable
    data class ModuleMetadata(
        @ProtoNumber(1) val name: String = "",
        @ProtoNumber(2) val onDemand: Boolean = false,
        @ProtoNumber(3) val instant: Boolean = false,
        @ProtoNumber(5) val target: ModuleTarget = ModuleTarget(),
        @ProtoNumber(6) val delivery: Int = 0,
    )

    @Serializable
    data class AssetSet(
        @ProtoNumber(1) val metadata: AssetMetadata = AssetMetadata(),
        @ProtoNumber(2) val apks: List<Apk> = emptyList(),
    )

    @Serializable
    data class AssetMetadata(@ProtoNumber(4) val delivery: Int = 0)

    @Serializable
    data class ModuleTarget(
        @ProtoNumber(1) val sdk: Target<Sdk>? = null,
        @ProtoNumber(2) val features: List<Feature> = emptyList(),
        @ProtoNumber(3) val countries: ByteArray? = null,
        @ProtoNumber(5) val groups: ByteArray? = null,
    )

    @Serializable
    data class Feature(@ProtoNumber(1) val required: FeatureName = FeatureName())

    @Serializable
    data class FeatureName(@ProtoNumber(1) val name: String = "", @ProtoNumber(2) val version: Int = 0)

    @Serializable
    data class Apk(
        @ProtoNumber(1) val target: ApkTarget = ApkTarget(),
        @ProtoNumber(2) val path: String = "",
        @ProtoNumber(3) val split: ByteArray? = null,
        @ProtoNumber(4) val standalone: ByteArray? = null,
        @ProtoNumber(7) val asset: ByteArray? = null,
    )

    @Serializable
    data class VariantTarget(
        @ProtoNumber(1) val sdk: Target<Sdk>? = null,
        @ProtoNumber(2) val abi: Target<Alias>? = null,
        @ProtoNumber(3) val density: Target<Density>? = null,
        @ProtoNumber(4) val multiAbi: ByteArray? = null,
        @ProtoNumber(5) val texture: ByteArray? = null,
        @ProtoNumber(6) val runtime: ByteArray? = null,
    )

    @Serializable
    data class ApkTarget(
        @ProtoNumber(1) val abi: Target<Alias>? = null,
        @ProtoNumber(3) val languages: Target<String>? = null,
        @ProtoNumber(4) val density: Target<Density>? = null,
        @ProtoNumber(5) val sdk: Target<Sdk>? = null,
        @ProtoNumber(6) val texture: ByteArray? = null,
        @ProtoNumber(7) val multiAbi: ByteArray? = null,
        @ProtoNumber(8) val sanitizer: ByteArray? = null,
        @ProtoNumber(9) val tier: ByteArray? = null,
        @ProtoNumber(10) val country: ByteArray? = null,
        @ProtoNumber(11) val group: ByteArray? = null,
    )

    @Serializable
    data class Target<T>(
        @ProtoNumber(1) val values: List<T> = emptyList(),
        @ProtoNumber(2) val alternatives: List<T> = emptyList(),
    ) {
        fun matches(select: (List<T>) -> T?): Boolean {
            val best = select(values + alternatives)
            return if (best == null) values.isEmpty() else best in values
        }
    }

    @Serializable
    data class Alias(@ProtoNumber(1) val value: Int = 0)

    @Serializable
    data class Sdk(@ProtoNumber(1) val min: Alias = Alias())

    @Serializable
    data class Density(@ProtoNumber(1) val alias: Int = 0, @ProtoNumber(2) val dpi: Int = 0) {
        val value get() = if (dpi > 0) dpi else densityAliases.getOrNull(alias) ?: 0
    }

    companion object {
        fun decode(bytes: ByteArray): BundleTable = ProtoBuf.decodeFromByteArray(serializer(), bytes)
    }
}

private val abiAliases = listOf("", "armeabi", "armeabi-v7a", "arm64-v8a", "x86", "x86_64", "mips", "mips64", "riscv64")
private val densityAliases = listOf(0, 0, 120, 160, 213, 240, 320, 480, 640)

internal data class InstallDevice(
    val sdk: Int,
    val abis: List<String>,
    val density: Int,
    val languages: Set<String>,
    val hasFeature: (String, Int) -> Boolean = { _, _ -> false },
) {
    private fun sdkMatches(target: BundleTable.Target<BundleTable.Sdk>?) = target == null || target.matches { all ->
        all.filter { it.min.value <= sdk }.maxByOrNull { it.min.value }
    }

    private fun abiMatches(target: BundleTable.Target<BundleTable.Alias>?) = target == null || target.matches { all ->
        abis.firstNotNullOfOrNull { abi -> all.firstOrNull { abiAliases.getOrNull(it.value) == abi } }
    }

    // As in Android resource selection, prefer downscaling when the two choices are close.
    fun bestDensity(available: List<Int>): Int? {
        val low = available.filter { it in 1..density }.maxOrNull()
        val high = available.filter { it > density }.minOrNull() ?: return low
        if (low == null) return high
        return if ((2L * low - density) * high > density.toLong() * density) low else high
    }

    private fun densityMatches(target: BundleTable.Target<BundleTable.Density>?) =
        target == null || target.matches { all ->
            val best = bestDensity(all.map { it.value })
            all.firstOrNull { it.value == best }
        }

    private fun matches(target: BundleTable.ApkTarget): Boolean = with(target) {
        if (!sdkMatches(sdk) || !abiMatches(abi) || !densityMatches(density)) return false
        if (texture != null || multiAbi != null || sanitizer != null || tier != null || country != null || group != null) {
            throw SplitArchiveException(SplitIssue.UNSUPPORTED)
        }
        val language = languages ?: return true
        if (language.values.isEmpty()) this@InstallDevice.languages.any { it !in language.alternatives }
        else language.values.any { it in this@InstallDevice.languages }
    }

    private fun includes(module: BundleTable.Module): Boolean = with(module.metadata) {
        !instant && !onDemand && delivery <= 1 && sdkMatches(target.sdk) &&
            target.countries == null && target.groups == null &&
            target.features.all { hasFeature(it.required.name, it.required.version) }
    }

    fun select(table: BundleTable): List<String> {
        val variant = table.variants.filter { variant ->
            val target = variant.target
            target.multiAbi == null && target.texture == null && target.runtime == null &&
                sdkMatches(target.sdk) && abiMatches(target.abi) && densityMatches(target.density) &&
                variant.modules.any { module ->
                    includes(module) && module.apks.any { it.split != null || it.standalone != null }
                }
        }.maxByOrNull { it.number } ?: throw SplitArchiveException(SplitIssue.INCOMPATIBLE)

        val candidates = variant.modules.filter(::includes).flatMap { it.apks }
            .filter { it.split != null || it.standalone != null }
        val apks = candidates.filter { matches(it.target) }
        if (apks.isEmpty()) throw SplitArchiveException(SplitIssue.INCOMPATIBLE)
        // Do not submit just the master and resource splits for a native app with no matching ABI.
        if (candidates.any { it.target.abi != null } && apks.none { it.target.abi != null }) {
            throw SplitArchiveException(SplitIssue.INCOMPATIBLE)
        }
        if (apks.any { it.standalone != null }) {
            if (apks.size != 1) throw SplitArchiveException(SplitIssue.INVALID)
            return listOf(apks.single().path)
        }
        val assets = table.assets.filter { it.metadata.delivery == 1 }.flatMap { it.apks }
            .filter { it.asset != null && matches(it.target) }
        return (apks + assets).map { it.path }
    }
}
