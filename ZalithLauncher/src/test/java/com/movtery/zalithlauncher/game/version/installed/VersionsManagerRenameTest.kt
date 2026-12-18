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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 */

package com.movtery.zalithlauncher.game.version.installed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VersionsManagerRenameTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun renamesDirectoryAndConventionalFiles() {
        val source = createVersion("1.21.1")

        assertTrue(renameVersionDirectory(source, "renamed"))

        val destination = File(temporaryFolder.root, "renamed")
        assertTrue(destination.isDirectory)
        assertFalse(source.exists())
        assertEquals("json-data", File(destination, "renamed.json").readText())
        assertEquals("jar-data", File(destination, "renamed.jar").readText())
        assertFalse(File(destination, "1.21.1.json").exists())
        assertFalse(File(destination, "1.21.1.jar").exists())
    }

    @Test
    fun refusesExistingDestinationWithoutChangingEitherVersion() {
        val source = createVersion("source")
        val destination = File(temporaryFolder.root, "destination").apply {
            mkdirs()
            resolve("keep.txt").writeText("existing-data")
        }

        assertFalse(renameVersionDirectory(source, "destination"))

        assertTrue(source.isDirectory)
        assertEquals("json-data", File(source, "source.json").readText())
        assertEquals("existing-data", File(destination, "keep.txt").readText())
    }

    @Test
    fun refusesBlankAndPathLikeNamesWithoutChangingSource() {
        val source = createVersion("source")

        assertFalse(renameVersionDirectory(source, ""))
        assertFalse(renameVersionDirectory(source, "../outside"))
        assertFalse(renameVersionDirectory(source, "nested/name"))

        assertTrue(source.isDirectory)
        assertEquals("json-data", File(source, "source.json").readText())
    }

    @Test
    fun refusesRenameWhenTargetJsonOrJarAlreadyExistsInsideSourceDirectory() {
        val source = createVersion("source")
        File(source, "destination.json").writeText("keep-json")
        File(source, "destination.jar").writeText("keep-jar")

        assertFalse(renameVersionDirectory(source, "destination"))

        assertTrue(source.isDirectory)
        assertEquals("json-data", File(source, "source.json").readText())
        assertEquals("jar-data", File(source, "source.jar").readText())
        assertEquals("keep-json", File(source, "destination.json").readText())
        assertEquals("keep-jar", File(source, "destination.jar").readText())
        assertFalse(File(temporaryFolder.root, "destination").exists())
    }

    @Test
    fun renamesDirectoryWhenConventionalFilesAreAbsent() {
        val source = File(temporaryFolder.root, "source").apply { mkdirs() }
        File(source, "custom.txt").writeText("custom-data")

        assertTrue(renameVersionDirectory(source, "renamed"))

        val destination = File(temporaryFolder.root, "renamed")
        assertEquals("custom-data", File(destination, "custom.txt").readText())
    }

    private fun createVersion(name: String): File {
        return File(temporaryFolder.root, name).apply {
            mkdirs()
            resolve("$name.json").writeText("json-data")
            resolve("$name.jar").writeText("jar-data")
        }
    }
}
