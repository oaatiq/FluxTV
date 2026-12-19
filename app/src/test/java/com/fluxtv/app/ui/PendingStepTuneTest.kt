package com.fluxtv.app.ui

import com.fluxtv.app.AppContainer
import com.fluxtv.app.data.settings.SavedPlaylist
import com.fluxtv.app.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * A pending step tune must not erase what the Viewer opened after stepping (MTV-019): the channel
 * list or a number being typed stays on screen when the delayed tune commits, while an explicit
 * choice of another channel still supersedes the pending step.
 *
 * The player is never built: the tests never report a video surface, so every tune path routes to
 * the controller's showWaitingForPicture and the tuned channel can be read from its status.
 *
 * Main is an unconfined test dispatcher: everything on the view model's scope runs at once where
 * it can and parks on its virtual scheduler where it delays, so a step's 400 ms wait is released
 * only by advancing the scheduler here.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PendingStepTuneTest {

    private val context = RuntimeEnvironment.getApplication()
    private val scheduler = TestCoroutineScheduler()
    private lateinit var vm: AppViewModel

    private class E(val name: String, val url: String, val group: String? = null)

    private fun serve(entries: List<E>) {
        val source = File(context.filesDir, "source.m3u")
        source.writeText(
            "#EXTM3U\n" + entries.joinToString("") { e ->
                val attrs = e.group?.let { "group-title=\"$it\"" } ?: ""
                "#EXTINF:-1 $attrs,${e.name}\n${e.url}\n"
            }
        )
    }

    /** [count] channels numbered 1..count, so "1" stays undecided while a channel 10 exists. */
    private fun many(count: Int) =
        (1..count).map { E("Channel $it", "http://p.example/live/u/p/$it.ts", group = "All") }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
        context.filesDir.listFiles()?.forEach { it.delete() }
        val source = File(context.filesDir, "source.m3u")
        serve(many(12))
        val settings = SettingsRepository(context)
        val playlist = SavedPlaylist(id = "p1", name = "Home", url = source.absolutePath, type = "file")
        runBlocking {
            settings.addPlaylist(playlist, activate = true)
            settings.setAutoUpdate(false)
        }
        val container = AppContainer(context)
        runBlocking { container.channelRepository.refresh(playlist) }
        vm = AppViewModel(context as android.app.Application, container)
        vm.onActivityResume()
        settle()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** Waits for the start's work on real threads (settings, cache) to reach Easy Mode. */
    private fun settle() {
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            // Bounded drain: runCurrent only runs tasks due at the current virtual time, so a
            // task that reschedules itself later cannot spin the wait forever (advanceUntilIdle
            // would, and has, hung the whole suite worker).
            repeat(50) { scheduler.runCurrent() }
            if (vm.uiState.value.mode == AppMode.EASY) return
            Thread.sleep(10)
        }
        assertEquals(AppMode.EASY, vm.uiState.value.mode)
    }

    private fun channelAt(number: Int) = vm.uiState.value.channels.first { it.number == number }

    private fun statusNumber() = vm.controller.status.value.channel?.number

    /** A lone CH+ tunes at once (tuneTo): the baseline the runs differ from. */
    @Test
    fun aLoneStepTunesAtOnce() {
        vm.channelUp()
        assertEquals(2, statusNumber())
    }

    /** Two quick CH+ form a run: the tune waits, then commits without touching the state. */
    @Test
    fun aStepRunTunesAfterItsWaitWithoutTouchingTheState() {
        vm.channelUp()
        vm.channelUp()
        assertEquals(2, statusNumber())
        scheduler.advanceTimeBy(400)
        scheduler.runCurrent()
        // Committed: no surface, so the channel waits for the picture, and nothing else changed.
        assertEquals(3, statusNumber())
        assertEquals(EasyOverlay.NONE, vm.uiState.value.overlay)
        assertEquals("", vm.uiState.value.numberEntry)
    }

    /** The channel list opened after a run stays on screen when the run's tune commits. */
    @Test
    fun aChannelListOpenedAfterARunSurvivesTheDelayedTune() {
        vm.channelUp()
        vm.channelUp()
        vm.openChannelList()
        assertEquals(EasyOverlay.CHANNEL_LIST, vm.uiState.value.overlay)
        scheduler.advanceTimeBy(400)
        scheduler.runCurrent()
        // The fix: the tune commits (the channel changes) and the list stays.
        assertEquals(3, statusNumber())
        assertEquals(EasyOverlay.CHANNEL_LIST, vm.uiState.value.overlay)
    }

    /** A number being typed after a run survives the delayed tune, and confirming then wins. */
    @Test
    fun aNumberEntryOpenedAfterARunSurvivesTheDelayedTuneAndConfirmWins() {
        vm.channelUp()
        vm.channelUp()
        vm.onDigit(1)
        assertEquals(EasyOverlay.NUMBER_ENTRY, vm.uiState.value.overlay)
        assertEquals("1", vm.uiState.value.numberEntry)
        scheduler.advanceTimeBy(400)
        scheduler.runCurrent()
        assertEquals(3, statusNumber())
        assertEquals(EasyOverlay.NUMBER_ENTRY, vm.uiState.value.overlay)
        assertEquals("1", vm.uiState.value.numberEntry)
        // Confirming the number now tunes to channel 1 for real.
        vm.confirmNumberEntry()
        assertEquals(1, statusNumber())
        assertEquals(EasyOverlay.NONE, vm.uiState.value.overlay)
        assertEquals("", vm.uiState.value.numberEntry)
    }

    /** An explicit choice of another channel after a run supersedes it: only that one plays. */
    @Test
    fun anExplicitChoiceAfterARunSupersedesThePendingTune() {
        vm.channelUp()
        vm.channelUp()
        vm.selectChannel(channelAt(7))
        scheduler.advanceTimeBy(400)
        scheduler.runCurrent()
        assertEquals(7, statusNumber())
    }

    /** A held step tunes after its longer wait, again without touching the state. */
    @Test
    fun aHeldStepTunesAfterItsLongerWait() {
        vm.channelStepHeld(upward = true)
        // Held alone is a run from the first press: nothing tunes until the wait ends.
        assertEquals(1, statusNumber())
        scheduler.advanceTimeBy(700)
        scheduler.runCurrent()
        assertEquals(2, statusNumber())
        assertEquals(EasyOverlay.NONE, vm.uiState.value.overlay)
    }

    /** The channel list opened after a held step survives the delayed tune too. */
    @Test
    fun aChannelListOpenedAfterAHeldStepSurvivesTheDelayedTune() {
        vm.channelStepHeld(upward = true)
        vm.openChannelList()
        assertEquals(EasyOverlay.CHANNEL_LIST, vm.uiState.value.overlay)
        scheduler.advanceTimeBy(700)
        scheduler.runCurrent()
        assertEquals(2, statusNumber())
        assertEquals(EasyOverlay.CHANNEL_LIST, vm.uiState.value.overlay)
    }
}
