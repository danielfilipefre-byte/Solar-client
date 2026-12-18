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

package com.movtery.zalithlauncher.coroutine

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskFlowExecutorTest {
    @Test
    fun isNotRunningAfterNormalCompletion() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val executor = TaskFlowExecutor(scope)
            val completed = CompletableDeferred<Unit>()

            assertFalse(executor.isRunning())
            executor.executePhasesAsync(onComplete = { completed.complete(Unit) })

            withTimeout(5_000) { completed.await() }
            withTimeout(5_000) {
                while (executor.isRunning()) yield()
            }
            assertFalse(executor.isRunning())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun rejectsSecondStartWhileFirstExecutionIsActive() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val executor = TaskFlowExecutor(scope)
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val rejected = CompletableDeferred<Throwable>()
            val completed = CompletableDeferred<Unit>()

            executor.executePhasesAsync(
                onStart = {
                    started.complete(Unit)
                    release.await()
                },
                onComplete = { completed.complete(Unit) }
            )
            withTimeout(5_000) { started.await() }
            assertTrue(executor.isRunning())

            executor.executePhasesAsync(onError = { rejected.complete(it) })
            val error = withTimeout(5_000) { rejected.await() }
            assertTrue(error is IllegalStateException)
            assertTrue(executor.isRunning())

            release.complete(Unit)
            withTimeout(5_000) { completed.await() }
            withTimeout(5_000) {
                while (executor.isRunning()) yield()
            }
            assertFalse(executor.isRunning())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun onStartFailureIsReportedAndExecutorCanBeReused() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val executor = TaskFlowExecutor(scope)
            val failure = IllegalArgumentException("start failed")
            val reported = CompletableDeferred<Throwable>()

            executor.executePhasesAsync(
                onStart = { throw failure },
                onError = { reported.complete(it) }
            )
            assertEquals(failure, withTimeout(5_000) { reported.await() })
            withTimeout(5_000) {
                while (executor.isRunning()) yield()
            }

            val completed = CompletableDeferred<Unit>()
            executor.executePhasesAsync(onComplete = { completed.complete(Unit) })
            withTimeout(5_000) { completed.await() }
            withTimeout(5_000) {
                while (executor.isRunning()) yield()
            }
            assertFalse(executor.isRunning())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cancellationDuringPhaseCallbackOnlyNotifiesOnce() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val executor = TaskFlowExecutor(scope)
            val phaseStarted = CompletableDeferred<Unit>()
            val cancellationCount = AtomicInteger()

            executor.addPhase(
                TaskFlowExecutor.TaskPhase(
                    tasks = emptyList(),
                    onComplete = {
                        phaseStarted.complete(Unit)
                        awaitCancellation()
                    }
                )
            )
            executor.executePhasesAsync(
                onCancel = { cancellationCount.incrementAndGet() }
            )

            withTimeout(5_000) { phaseStarted.await() }
            assertTrue(executor.isRunning())

            executor.cancel()
            withTimeout(5_000) {
                while (executor.isRunning()) yield()
            }

            assertEquals(1, cancellationCount.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun cancellationResetsRunningState() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val executor = TaskFlowExecutor(scope)
            val started = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()

            executor.executePhasesAsync(
                onStart = {
                    started.complete(Unit)
                    awaitCancellation()
                },
                onCancel = { cancelled.complete(Unit) }
            )
            withTimeout(5_000) { started.await() }
            assertTrue(executor.isRunning())

            executor.cancel()
            withTimeout(5_000) { cancelled.await() }
            withTimeout(5_000) {
                while (executor.isRunning()) yield()
            }
            assertFalse(executor.isRunning())
        } finally {
            scope.cancel()
        }
    }
}
