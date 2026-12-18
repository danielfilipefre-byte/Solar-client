/*
 * Zalith Launcher 2
 * Copyright (C) 2025-2026 MovTery <movtery228@qq.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/gpl-3.0.txt>.
 */

package com.movtery.zalithlauncher.game.version.installed

import com.movtery.zalithlauncher.game.path.getGameHome
import com.movtery.zalithlauncher.game.path.getVersionsHome
import com.movtery.zalithlauncher.game.version.installed.utils.parseJsonToVersionInfo
import com.movtery.zalithlauncher.utils.logging.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.apache.commons.io.FileUtils
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

private const val TAG = "VersionsManager"

object VersionsManager {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val mutex = Mutex()
    private val listeners: MutableList<suspend () -> Unit> = CopyOnWriteArrayList()

    /**
     * 注册版本列表刷新监听器
     */
    fun registerListener(listener: suspend () -> Unit) {
        listeners.add(listener)
    }

    /**
     * 移除版本列表刷新监听器
     */
    fun unregisterListener(listener: suspend () -> Unit) {
        listeners.remove(listener)
    }

    private val _versions = MutableStateFlow<List<Version>>(emptyList())
    /** 当前所有的游戏版本 */
    val versions = _versions.asStateFlow()

    /**
     * 当前的游戏信息
     */
    var gameInfo: CurrentGameInfo? = null
        private set

    private val _currentVersion = MutableStateFlow<Version?>(null)
    val currentVersion = _currentVersion.asStateFlow()

    private var currentJob: Job? = null

    private val _isRefreshing = MutableStateFlow(false)
    /** 是否正在刷新版本 */
    val isRefreshing = _isRefreshing.asStateFlow()

    /**
     * 检查版本是否已经存在
     */
    fun isVersionExists(versionName: String, checkJson: Boolean = false): Boolean {
        val folder = File(getVersionsHome(), versionName)
        //保证版本文件夹存在的同时，也应保证其版本json文件存在
        return if (checkJson) File(folder, "${folder.name}.json").exists()
        else folder.exists()
    }

    /**
     * 刷新所有版本
     * @param tag 是由谁发起的刷新，输出到日志方便定位
     * @param trySetVersion 在刷新完成后尝试设置当前版本
     */
    fun refresh(tag: String, trySetVersion: String? = null) {
        currentJob?.cancel()
        currentJob = scope.launch {
            mutex.withLock {
                _isRefreshing.update { true }
                Logger.debug(TAG, "Initiated by $tag: starting to refresh the version list.")

                //本次刷新绑定的游戏目录，避免刷新过程中目录切换导致数据串目录
                val gameHome = getGameHome()

                if (trySetVersion != null) {
                    saveCurrentVersion(trySetVersion, refresh = false)
                    Logger.debug(TAG, "Has attempted to save the current version: $trySetVersion")
                }

                _versions.update { emptyList() }

                val newVersions = mutableListOf<Version>()
                File(getVersionsHome(gameHome)).listFiles()?.forEach { versionFile ->
                    runCatching {
                        processVersionFile(gameHome, versionFile)
                    }.getOrNull()?.let {
                        newVersions.add(it)
                    }
                }

                _versions.update { newVersions.sortedWith(VersionComparator) }

                gameInfo = refreshCurrentInfo(gameHome)
                Logger.debug(TAG, "Version list refreshed, refreshing the current version now.")
                refreshCurrentVersion()

                listeners.forEach { listener ->
                    runCatching { listener() }.onFailure { e ->
                        if (e is CancellationException) throw e
                        Logger.error(TAG, "A version refresh listener threw an exception.", e)
                    }
                }

                //清理随已失效的旧版本对象创建的 ViewModelStore（仍被承载屏幕持有的会被跳过）
                VersionViewModelStores.clearStale(newVersions)

                _isRefreshing.update { false }
            }
        }
    }

    /**
     * 执行在版本列表刷新完成后可执行的任务
     */
    suspend fun waitForRefresh() {
        mutex.withLock {}
    }

    private fun processVersionFile(gameHome: String, versionFile: File): Version? {
        val version = loadVersion(gameHome, versionFile.name) ?: return null
        Logger.info(TAG,
            "Identified and added version: ${version.getVersionName()}, " +
                    "Path: (${version.getVersionPath()}), " +
                    "Info: ${version.getVersionInfo()?.getInfoString()}"
        )
        return version
    }

    /**
     * 加载指定游戏目录下的单个版本
     * @return 版本不存在或不是有效版本文件夹时返回 null
     */
    fun loadVersion(gameHome: String, versionName: String): Version? {
        val versionFile = File(getVersionsHome(gameHome), versionName)
        if (!versionFile.exists() || !versionFile.isDirectory) return null

        var isVersion = false

        //通过判断是否存在版本的.json文件，来确定其是否为一个版本
        val jsonFile = File(versionFile, "${versionFile.name}.json")
        val versionInfo = if (jsonFile.exists() && jsonFile.isFile) {
            parseJsonToVersionInfo(jsonFile)?.also {
                //如果解析失败了，可能不是标准版本
                //保险起见，只有解析成功了的版本，才会被判定为有效版本
                isVersion = true
            }
        } else {
            null
        }

        val versionConfig = VersionConfig.parseConfig(versionFile)

        return Version(
            versionFile.name,
            gameHome,
            versionConfig,
            versionInfo,
            isVersion,
            versionInfo.getVersionType()
        )
    }

    private fun refreshCurrentVersion() {
        val version = run {
            val currentList = _versions.value
            if (currentList.isEmpty()) return@run null

            fun getVersionByFirst(): Version? {
                return currentList.find { it.isValid() }?.apply {
                    //确保版本有效
                    saveCurrentVersion(getVersionName(), refresh = false)
                }
            }

            runCatching {
                val versionString = gameInfo!!.version
                currentList.getVersion(versionString) ?: run {
                    Logger.debug(TAG, "Stored version $versionString not found, using the first available version instead.")
                    getVersionByFirst()
                }
            }.onFailure { e ->
                Logger.warning(TAG, "The current version information has not been initialized yet.", e)
            }.getOrElse {
                getVersionByFirst()
            }
        }.also { version ->
            Logger.debug(TAG, "The current version is: ${version?.getVersionName()}")
        }

        _currentVersion.update { version }
    }

    private fun List<Version>.getVersion(name: String?): Version? {
        name?.let { versionName ->
            return find { it.getVersionName() == versionName }?.takeIf { it.isValid() }
        }
        return null
    }

    /**
     * 保存当前选择的版本
     * @return 是否执行保存
     */
    fun saveVersion(version: Version, refresh: Boolean = true): Boolean {
        if (!version.isValid()) return false
        saveCurrentVersion(version.getVersionName(), refresh)
        return true
    }

    /**
     * 保存当前选择的版本
     */
    fun saveCurrentVersion(versionName: String, refresh: Boolean = true) {
        runCatching {
            gameInfo!!.apply {
                version = versionName
                saveCurrentInfo(getGameHome())
            }
            if (refresh) {
                Logger.debug(TAG, "Current game info file saved, refreshing the current version now.")
                refreshCurrentVersion()
            }
        }.onFailure { e ->
            Logger.error(TAG, "An exception occurred while saving the currently selected version information.", e)
        }
    }

    /**
     * 重命名当前版本。目标已存在或名称非法时会拒绝；文件系统操作失败时抛出异常。
     * @param refresh 重命名成功后，是否触发刷新
     */
    fun renameVersion(
        version: Version,
        name: String,
        refresh: Boolean = true
    ) {
        val currentVersionName = _currentVersion.value?.getVersionName()
        val saveToCurrent = version.getVersionName() == currentVersionName

        if (!renameVersionDirectory(version.getVersionPath(), name)) {
            val message = "Could not rename version ${version.getVersionName()} to $name. No existing destination was overwritten."
            Logger.warning(TAG, message)
            throw IllegalStateException(message)
        }

        if (saveToCurrent) {
            saveCurrentVersion(name, refresh = false)
        }

        if (refresh) refresh("VersionsManager.renameVersion")
    }

    /**
     * 将选中的版本复制为一个新的版本
     * @param version 选中的版本
     * @param name 新的版本的名称
     * @param copyAllFile 是否复制全部文件
     */
    fun copyVersion(version: Version, name: String, copyAllFile: Boolean) {
        val versionsFolder = version.getVersionsFolder()
        val newVersion = File(versionsFolder, name)

        val originalName = version.getVersionName()

        //新版本的json与jar文件
        val newJsonFile = File(newVersion, "$name.json")
        val newJarFile = File(newVersion, "$name.jar")

        val originalVersionFolder = version.getVersionPath()
        if (copyAllFile) {
            //启用复制所有文件时，直接将原文件夹整体复制到新版本
            FileUtils.copyDirectory(originalVersionFolder, newVersion)
            //重命名json、jar文件
            val jsonFile = File(newVersion, "$originalName.json")
            val jarFile = File(newVersion, "$originalName.jar")
            if (jsonFile.exists()) jsonFile.renameTo(newJsonFile)
            if (jarFile.exists()) jarFile.renameTo(newJarFile)
        } else {
            //不复制所有文件时，仅复制并重命名json、jar文件
            val originalJsonFile = File(originalVersionFolder, "$originalName.json")
            val originalJarFile = File(originalVersionFolder, "$originalName.jar")
            newVersion.mkdirs()
            // versions/1.21.3/1.21.3.json -> versions/name/name.json
            if (originalJsonFile.exists()) originalJsonFile.copyTo(newJsonFile)
            // versions/1.21.3/1.21.3.jar -> versions/name/name.jar
            if (originalJarFile.exists()) originalJarFile.copyTo(newJarFile)
        }

        //保存版本配置文件
        version.getVersionConfig().copy().let { config ->
            config.setVersionPath(newVersion)
            config.isolationType = SettingState.ENABLE
            config.saveWithThrowable()
        }

        refresh("VersionsManager.copyVersion")
    }

    /**
     * 删除版本
     */
    fun deleteVersion(version: Version) {
        FileUtils.deleteQuietly(version.getVersionPath())
        refresh("VersionsManager.deleteVersion")
    }
}

/**
 * Renames a version directory and its conventional JSON/JAR files.
 * Existing destinations are never overwritten. If a file rename fails,
 * completed moves are rolled back where possible.
 */
internal fun renameVersionDirectory(versionFolder: File, name: String): Boolean {
    if (!versionFolder.isDirectory || name.isBlank()) return false
    if (name == "." || name == ".." || name.contains('/') || name.contains('\\')) return false

    val parent = versionFolder.parentFile ?: return false
    val renameFolder = File(parent, name)
    if (renameFolder.exists()) return false
    if (runCatching { versionFolder.canonicalFile == renameFolder.canonicalFile }.getOrDefault(true)) {
        return false
    }

    val originalName = versionFolder.name
    val sourceJson = File(versionFolder, "$originalName.json")
    val sourceJar = File(versionFolder, "$originalName.jar")
    val destinationJson = File(versionFolder, "$name.json")
    val destinationJar = File(versionFolder, "$name.jar")

    // Do not let renameTo replace a same-directory file with the target name.
    if ((sourceJson.exists() && destinationJson.exists()) ||
        (sourceJar.exists() && destinationJar.exists())
    ) {
        return false
    }
    if (!moveWithoutReplacement(versionFolder, renameFolder)) return false

    val oldJson = File(renameFolder, "$originalName.json")
    val newJson = File(renameFolder, "$name.json")
    val oldJar = File(renameFolder, "$originalName.jar")
    val newJar = File(renameFolder, "$name.jar")
    var jsonMoved = false
    var jarMoved = false

    fun rollback(): Boolean {
        var restored = true
        if (jarMoved && newJar.exists()) restored = moveWithoutReplacement(newJar, oldJar) && restored
        if (jsonMoved && newJson.exists()) restored = moveWithoutReplacement(newJson, oldJson) && restored
        restored = moveWithoutReplacement(renameFolder, versionFolder) && restored
        return restored
    }

    if (oldJson.exists()) {
        if (!moveWithoutReplacement(oldJson, newJson)) {
            rollback()
            return false
        }
        jsonMoved = true
    }
    if (oldJar.exists()) {
        if (!moveWithoutReplacement(oldJar, newJar)) {
            rollback()
            return false
        }
        jarMoved = true
    }
    return true
}

private fun moveWithoutReplacement(source: File, destination: File): Boolean =
    runCatching {
        // Files.move without REPLACE_EXISTING refuses to overwrite a path created
        // after the initial collision check (unlike platform-dependent renameTo).
        Files.move(source.toPath(), destination.toPath())
    }.isSuccess
