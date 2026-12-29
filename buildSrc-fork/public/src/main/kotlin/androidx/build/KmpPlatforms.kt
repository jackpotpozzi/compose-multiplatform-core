/*
 * Copyright 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.build

import androidx.build.gradle.extraPropertyOrNull
import org.gradle.api.Project
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.findByType
import org.jetbrains.androidx.build.ComposePlatforms

/**
 * A comma-separated list of target platform groups you wish to enable or disable.
 *
 * For example, `-jvm,+mac,+linux,+js` disables all JVM (including Android) target platforms and
 * enables all Mac (including iOS), Linux, and JavaScript target platforms.
 */
const val ENABLED_KMP_TARGET_PLATFORMS = "androidx.enabled.kmp.target.platforms"

/** Target platform groups supported by the AndroidX implementation of Kotlin multi-platform. */
enum class PlatformGroup {
    JVM,
    JS,
    WASM,
    MAC,
    WINDOWS,
    LINUX,
    DESKTOP,
    ANDROID_NATIVE;

    companion object {
        /** Target platform groups which require native compilation (e.g. LLVM). */
        val native = listOf(MAC, LINUX, WINDOWS, ANDROID_NATIVE)

        /**
         * Target platform groups which are enabled by default. We currently enable all platforms by
         * default.
         */
        val enabledByDefault = listOf(ANDROID_NATIVE, DESKTOP, JS, JVM, LINUX, MAC, WASM, WINDOWS)
    }
}

/** Target platforms supported by the AndroidX implementation of Kotlin multi-platform. */
enum class PlatformIdentifier(val id: String, val group: PlatformGroup) {
    JVM("jvm", PlatformGroup.JVM),
    JVM_STUBS("jvmStubs", PlatformGroup.JVM),
    JS("js", PlatformGroup.JS),
    WASM_JS("wasmJs", PlatformGroup.WASM),
    ANDROID("android", PlatformGroup.JVM),
    ANDROID_NATIVE_ARM32("androidNativeArm32", PlatformGroup.ANDROID_NATIVE),
    ANDROID_NATIVE_ARM64("androidNativeArm64", PlatformGroup.ANDROID_NATIVE),
    ANDROID_NATIVE_X86("androidNativeX86", PlatformGroup.ANDROID_NATIVE),
    ANDROID_NATIVE_X64("androidNativeX64", PlatformGroup.ANDROID_NATIVE),
    MAC_ARM_64("macosarm64", PlatformGroup.MAC),
    MINGW_X_64("mingwx64", PlatformGroup.WINDOWS),
    LINUX_ARM_64("linuxarm64", PlatformGroup.LINUX),
    LINUX_X_64("linuxx64", PlatformGroup.LINUX),
    LINUX_X_64_STUBS("linuxx64Stubs", PlatformGroup.LINUX),
    IOS_SIMULATOR_ARM_64("iossimulatorarm64", PlatformGroup.MAC),
    IOS_ARM_64("iosarm64", PlatformGroup.MAC),
    WATCHOS_SIMULATOR_ARM_64("watchossimulatorarm64", PlatformGroup.MAC),
    WATCHOS_ARM_32("watchosarm32", PlatformGroup.MAC),
    WATCHOS_ARM_64("watchosarm64", PlatformGroup.MAC),
    WATCHOS_DEVICE_ARM_64("watchosdevicearm64", PlatformGroup.MAC),
    TVOS_SIMULATOR_ARM_64("tvossimulatorarm64", PlatformGroup.MAC),
    TVOS_ARM_64("tvosarm64", PlatformGroup.MAC),
    DESKTOP("desktop", PlatformGroup.JVM);

    companion object {
        private val byId = PlatformIdentifier.entries.associateBy { it.id }

        fun fromId(id: String): PlatformIdentifier? = byId[id]
    }
}

internal data class KmpTargetPlatformConfig(
    val enabledGroups: Set<PlatformGroup>,
    val disabledIdentifiers: Set<PlatformIdentifier>,
    val explicitlyEnabledIdentifiers: Set<PlatformIdentifier>,
) {
    fun isGroupEnabled(group: PlatformGroup): Boolean =
        enabledGroups.contains(group) || explicitlyEnabledIdentifiers.any { it.group == group }

    fun isIdentifierEnabled(identifier: PlatformIdentifier): Boolean {
        if (identifier in disabledIdentifiers) return false
        if (identifier in explicitlyEnabledIdentifiers) return true
        return if (identifier == PlatformIdentifier.DESKTOP) {
            enabledGroups.contains(PlatformGroup.DESKTOP)
        } else {
            enabledGroups.contains(identifier.group)
        }
    }
}

internal fun parseTargetPlatformConfig(flag: String?): KmpTargetPlatformConfig {
    if (flag.isNullOrBlank()) {
        return KmpTargetPlatformConfig(
            enabledGroups = PlatformGroup.enabledByDefault.toSortedSet(),
            disabledIdentifiers = emptySet(),
            explicitlyEnabledIdentifiers = emptySet(),
        )
    }
    val enabledGroups = PlatformGroup.enabledByDefault.toMutableSet()
    val disabledIdentifiers = mutableSetOf<PlatformIdentifier>()
    val explicitlyEnabledIdentifiers = mutableSetOf<PlatformIdentifier>()
    flag.split(",").forEach { rawToken ->
        val token = rawToken.trim()
        val directive = token.firstOrNull() ?: ""
        val platform = token.drop(1)
        val matchedGroups = matchingPlatformGroupsOrNull(platform)
        val matchedIdentifier =
            if (matchedGroups == null) matchingPlatformIdentifierOrNull(platform) else null
        when {
            directive == '+' && matchedGroups != null -> {
                enabledGroups.addAll(matchedGroups)
                disabledIdentifiers.removeAll { it.group in matchedGroups }
            }
            directive == '-' && matchedGroups != null -> {
                enabledGroups.removeAll(matchedGroups)
                explicitlyEnabledIdentifiers.removeAll { it.group in matchedGroups }
            }
            directive == '+' && matchedIdentifier != null -> {
                disabledIdentifiers.remove(matchedIdentifier)
                explicitlyEnabledIdentifiers.add(matchedIdentifier)
            }
            directive == '-' && matchedIdentifier != null -> {
                disabledIdentifiers.add(matchedIdentifier)
                explicitlyEnabledIdentifiers.remove(matchedIdentifier)
            }
            else -> {
                throw RuntimeException("Invalid value $flag for $ENABLED_KMP_TARGET_PLATFORMS")
            }
        }
    }
    return KmpTargetPlatformConfig(
        enabledGroups = enabledGroups.toSortedSet(),
        disabledIdentifiers = disabledIdentifiers,
        explicitlyEnabledIdentifiers = explicitlyEnabledIdentifiers,
    )
}

fun parseTargetPlatformsFlag(flag: String?): Set<PlatformGroup> =
    parseTargetPlatformConfig(flag).enabledGroups

private fun matchingPlatformGroupsOrNull(flag: String): List<PlatformGroup>? =
    if (flag.equals("native", ignoreCase = true)) {
        PlatformGroup.native
    } else {
        PlatformGroup.entries.firstOrNull { it.name.equals(flag, ignoreCase = true) }?.let(::listOf)
    }

private fun matchingPlatformIdentifierOrNull(flag: String): PlatformIdentifier? =
    PlatformIdentifier.entries.firstOrNull {
        it.id.equals(flag, ignoreCase = true) || it.name.equals(flag, ignoreCase = true)
    }

private val Project.kmpPlatformConfig: KmpTargetPlatformConfig
    get() {
        val extension: KmpPlatformsExtension =
            extensions.findByType() ?: extensions.create("androidx.build.KmpPlatforms", this)
        return extension.kmpPlatformConfig
    }

/** Extension used to store parsed KMP configuration information. */
private open class KmpPlatformsExtension(project: Project) {
    val kmpPlatformConfig = run {
        val explicitFlag = project.extraPropertyOrNull(ENABLED_KMP_TARGET_PLATFORMS) as? String
        val base = parseTargetPlatformConfig(explicitFlag)
        val composePlatformsProp = project.findProperty("compose.platforms")?.toString()
        if (!explicitFlag.isNullOrBlank() || composePlatformsProp.isNullOrBlank()) {
            base
        } else {
            val requested = ComposePlatforms.parse(composePlatformsProp)
            val targetToPlatform = mapOf(
                PlatformIdentifier.ANDROID to ComposePlatforms.Android,
                PlatformIdentifier.MAC_ARM_64 to ComposePlatforms.MacosArm64,
                PlatformIdentifier.IOS_ARM_64 to ComposePlatforms.IosArm64,
                PlatformIdentifier.IOS_SIMULATOR_ARM_64 to ComposePlatforms.IosSimulatorArm64,
                PlatformIdentifier.WATCHOS_ARM_64 to ComposePlatforms.WatchosArm64,
                PlatformIdentifier.WATCHOS_DEVICE_ARM_64 to ComposePlatforms.WatchosArm64,
                PlatformIdentifier.WATCHOS_SIMULATOR_ARM_64 to ComposePlatforms.WatchosSimulatorArm64,
                PlatformIdentifier.TVOS_ARM_64 to ComposePlatforms.TvosArm64,
                PlatformIdentifier.TVOS_SIMULATOR_ARM_64 to ComposePlatforms.TvosSimulatorArm64,
                PlatformIdentifier.LINUX_X_64 to ComposePlatforms.LinuxX64,
                PlatformIdentifier.LINUX_ARM_64 to ComposePlatforms.LinuxArm64,
                PlatformIdentifier.MINGW_X_64 to ComposePlatforms.MingwX64,
            )
            val unrequestedTargets = targetToPlatform
                .filterValues { it !in requested }
                .keys
            val enabledGroups = base.enabledGroups.toMutableSet().apply {
                if (ComposePlatforms.Desktop !in requested) remove(PlatformGroup.DESKTOP)
                if (ComposePlatforms.Js !in requested) remove(PlatformGroup.JS)
                if (ComposePlatforms.WasmJs !in requested) remove(PlatformGroup.WASM)
            }
            base.copy(
                enabledGroups = enabledGroups,
                disabledIdentifiers = base.disabledIdentifiers + unrequestedTargets,
            )
        }
    }
}

fun Project.isPlatformEnabled(identifier: PlatformIdentifier): Boolean =
    kmpPlatformConfig.isIdentifierEnabled(identifier)

fun Project.enableJs(): Boolean = kmpPlatformConfig.isGroupEnabled(PlatformGroup.JS)

fun Project.enableAndroidNative(): Boolean =
    kmpPlatformConfig.isGroupEnabled(PlatformGroup.ANDROID_NATIVE)

fun Project.enableMacosArm64(): Boolean = isPlatformEnabled(PlatformIdentifier.MAC_ARM_64)

fun Project.enableIosArm64(): Boolean = isPlatformEnabled(PlatformIdentifier.IOS_ARM_64)

fun Project.enableIosSimulatorArm64(): Boolean =
    isPlatformEnabled(PlatformIdentifier.IOS_SIMULATOR_ARM_64)

fun Project.enableWatchosArm64(): Boolean = isPlatformEnabled(PlatformIdentifier.WATCHOS_ARM_64)

fun Project.enableWatchosDeviceArm64(): Boolean =
    isPlatformEnabled(PlatformIdentifier.WATCHOS_DEVICE_ARM_64)

fun Project.enableWatchosSimulatorArm64(): Boolean =
    isPlatformEnabled(PlatformIdentifier.WATCHOS_SIMULATOR_ARM_64)

fun Project.enableTvosArm64(): Boolean = isPlatformEnabled(PlatformIdentifier.TVOS_ARM_64)

fun Project.enableTvosSimulatorArm64(): Boolean =
    isPlatformEnabled(PlatformIdentifier.TVOS_SIMULATOR_ARM_64)

fun Project.enableMac(): Boolean =
    enableMacosArm64() ||
        enableIosArm64() ||
        enableIosSimulatorArm64() ||
        enableWatchosArm64() ||
        enableWatchosDeviceArm64() ||
        enableWatchosSimulatorArm64() ||
        enableTvosArm64() ||
        enableTvosSimulatorArm64()

fun Project.enableWindows(): Boolean = isPlatformEnabled(PlatformIdentifier.MINGW_X_64)

fun Project.enableLinuxX64(): Boolean = isPlatformEnabled(PlatformIdentifier.LINUX_X_64)

fun Project.enableLinuxArm64(): Boolean = isPlatformEnabled(PlatformIdentifier.LINUX_ARM_64)

fun Project.enableLinux(): Boolean = enableLinuxX64() || enableLinuxArm64()

fun Project.enableAndroid(): Boolean = isPlatformEnabled(PlatformIdentifier.ANDROID)

fun Project.enableJvm(): Boolean = kmpPlatformConfig.isGroupEnabled(PlatformGroup.JVM)

fun Project.enableDesktop(): Boolean = kmpPlatformConfig.isGroupEnabled(PlatformGroup.DESKTOP)

fun Project.enableWasmJs(): Boolean = kmpPlatformConfig.isGroupEnabled(PlatformGroup.WASM)
