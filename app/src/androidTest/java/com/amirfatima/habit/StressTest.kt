package com.amirfatima.habit

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** In-memory stand-in for Firebase, shared by "phones" in a test. Never touches real data. */
class FakeCloud {
    val docs = ConcurrentHashMap<String, String>()
    @Volatile var offline = false
    val pushes = AtomicInteger()
    /** Raise to make syncs slow, to test changes made while a sync is still running. */
    @Volatile var latencyMs = 30L

    inner class Phone : Remote {
        override val enabled = true
        override fun push(code: String, key: String, data: PersonData) {
            if (offline) throw IOException("offline")
            Thread.sleep(latencyMs) // a little network latency
            pushes.incrementAndGet()
            docs["$code/$key"] = data.toJson().toString()
        }
        override fun pull(code: String, key: String): PersonData? {
            if (offline) throw IOException("offline")
            Thread.sleep(latencyMs / 3)
            return docs["$code/$key"]?.let { PersonData.fromJson(org.json.JSONObject(it)) }
        }
    }

    fun doc(code: String, key: String) = docs["$code/$key"]?.let { PersonData.fromJson(org.json.JSONObject(it)) }
}

/** Stress and sync tests. Each "phone" is an AppStore with its own storage and a fake cloud. */
@RunWith(AndroidJUnit4::class)
class StressTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context get() = inst.targetContext
    private val names = mutableListOf<String>()
    private val today = LocalDate.now()

    private fun phone(cloud: FakeCloud, name: String): AppStore {
        names += name
        ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        var s: AppStore? = null
        inst.runOnMainSync { s = AppStore(ctx, cloud.Phone(), prefsName = name, pushDelayMs = 50) }
        return s!!
    }

    private fun reopen(cloud: FakeCloud, name: String): AppStore {
        var s: AppStore? = null
        inst.runOnMainSync { s = AppStore(ctx, cloud.Phone(), prefsName = name, pushDelayMs = 50) }
        return s!!
    }

    private fun main(block: () -> Unit) = inst.runOnMainSync(block)

    private fun waitFor(what: String, timeoutMs: Long = 10_000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            var ok = false
            main { ok = cond() }
            if (ok) return
            Thread.sleep(50)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    private fun idle(s: AppStore) { Thread.sleep(250); waitFor("sync idle") { !s.syncing } }

    @Before fun setUp() { names.clear() }
    @After fun tearDown() { names.forEach { ctx.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() } }

    @Test fun manyHabitsSurviveRestart() {
        val cloud = FakeCloud()
        val a = phone(cloud, "t_many")
        main { a.chooseIdentity("amir") }
        main { repeat(60) { i -> a.saveHabit(Habit.new("Habit number $i with a fairly long name", "🎯", i)) } }
        main { a.my.habits.take(30).forEach { a.deleteHabit(it.id) } }
        main { val last = a.my.habits.last(); repeat(10) { a.moveHabit(last.id, up = true) } }
        val before = a.my
        val again = reopen(cloud, "t_many")
        assertEquals(36, again.my.habits.size)
        assertEquals(before.habits, again.my.habits)
    }

    @Test fun rapidTickingStaysConsistentAndBatchesUploads() {
        val cloud = FakeCloud()
        val a = phone(cloud, "t_rapid")
        main { a.chooseIdentity("amir"); a.saveHabit(Habit.new("Extra", "🎯", 1)) }
        main { a.createHousehold() }
        idle(a)
        val ids = a.my.habits.map { it.id }
        val pushesBefore = cloud.pushes.get()
        // 300 taps across habits and the last 7 days, like someone hammering the screen.
        val expected = mutableMapOf<Pair<String, LocalDate>, Boolean>()
        main {
            repeat(300) { i ->
                val id = ids[i % ids.size]
                val d = today.minusDays((i % 7).toLong())
                a.toggle(id, d)
                expected[id to d] = !(expected[id to d] ?: false)
            }
        }
        expected.forEach { (k, v) -> assertEquals("tick ${k}", v, a.my.isDone(k.first, k.second)) }
        idle(a)
        val uploads = cloud.pushes.get() - pushesBefore
        assertTrue("300 taps should be batched, got $uploads uploads", uploads <= 3)
        val cloudCopy = cloud.doc(a.household, "amir")!!
        assertEquals(a.my.done, cloudCopy.done)
        // Ticking a habit that was just deleted must not crash or record anything.
        main { a.deleteHabit(ids[0]); a.toggle(ids[0], today) }
        assertFalse(a.my.isDone(ids[0], today) && a.my.habits.any { it.id == ids[0] })
    }

    @Test fun offlineEditsUploadWhenBackOnline() {
        val cloud = FakeCloud()
        val a = phone(cloud, "t_off")
        main { a.chooseIdentity("amir"); a.createHousehold() }
        idle(a)
        cloud.offline = true
        val h = a.my.habits.first()
        main { a.toggle(h.id, today) }
        idle(a)
        assertTrue(a.syncStatus, a.syncStatus.startsWith("Offline"))
        assertTrue("local tick kept while offline", a.my.isDone(h.id, today))
        // App killed while offline: the tick must survive.
        val b = reopen(cloud, "t_off")
        assertTrue(b.my.isDone(h.id, today))
        cloud.offline = false
        main { b.syncNow() }
        waitFor("upload after reconnect") { cloud.doc(b.household, "amir")?.isDone(h.id, today) == true }
        // The status updates once the whole sync (upload, then the partner's download) has finished.
        waitFor("status shows synced") { b.syncStatus.startsWith("Synced") }
    }

    @Test fun twoPartnersSeeEachOther() {
        val cloud = FakeCloud()
        val amir = phone(cloud, "t_pa")
        val fatima = phone(cloud, "t_pf")
        main { amir.chooseIdentity("amir"); fatima.chooseIdentity("fatima") }
        var code = ""
        main { code = amir.createHousehold() }
        // Fatima pastes the whole WhatsApp message, with odd spacing and capitals.
        main { assertTrue(fatima.joinHousehold("My Habits sharing code: ${code.uppercase().replace("-", " - ")}\nOpen the app…")) }
        assertEquals(code, fatima.household)
        // Both tick at the same moment.
        val ha = amir.my.habits[1]; val hf = fatima.my.habits[2]
        main { amir.toggle(ha.id, today); fatima.toggle(hf.id, today) }
        idle(amir); idle(fatima)
        main { amir.syncNow(); fatima.syncNow() }
        waitFor("amir sees fatima") { amir.partner?.isDone(hf.id, today) == true }
        waitFor("fatima sees amir") { fatima.partner?.isDone(ha.id, today) == true }
        main { fatima.rename("Fatima K") }
        idle(fatima)
        main { amir.syncNow() }
        waitFor("rename reaches amir") { amir.partnerName == "Fatima K" }
    }

    @Test fun nudgesCountsAndSchedulesReachThePartner() {
        val cloud = FakeCloud()
        val amir = phone(cloud, "t_na")
        val fatima = phone(cloud, "t_nf")
        main { amir.chooseIdentity("amir"); fatima.chooseIdentity("fatima") }
        var code = ""
        main { code = amir.createHousehold() }
        main { assertTrue(fatima.joinHousehold(code)) }
        idle(amir); idle(fatima)
        main { fatima.syncNow() }; idle(fatima)
        val seenBefore = ctx.getSharedPreferences("t_nf", Context.MODE_PRIVATE).getLong("seen_nudge_at", 0)
        assertTrue("seen marker set on first sync", seenBefore > 0)
        // Amir nudges, then adds a Mon/Wed/Fri habit; Fatima drinks 3 glasses.
        Thread.sleep(5)
        main { amir.sendNudge("nudge") }
        main { amir.saveHabit(Habit.new("Gym", "💪", 0, days = setOf(1, 3, 5))) }
        val water = fatima.my.habits.first { it.isCount }
        main { repeat(3) { fatima.addCount(water.id, today, +1) } }
        idle(amir); idle(fatima)
        main { amir.syncNow(); fatima.syncNow() }
        idle(amir); idle(fatima)
        main { fatima.syncNow() }
        waitFor("fatima gets the nudge") { fatima.partner?.nudges?.any { it.kind == "nudge" } == true }
        waitFor("fatima marks it seen") {
            ctx.getSharedPreferences("t_nf", Context.MODE_PRIVATE).getLong("seen_nudge_at", 0) > seenBefore
        }
        waitFor("fatima sees amir's schedule") { fatima.partner?.habits?.firstOrNull { it.name == "Gym" }?.days == setOf(1, 3, 5) }
        waitFor("amir sees 3 glasses") { amir.partner?.count(water, today) == 3 }
        assertFalse(amir.partner!!.isDone(water.id, today))
        main { repeat(5) { fatima.addCount(water.id, today, +1) } }
        idle(fatima); main { amir.syncNow() }
        waitFor("8 of 8 counts as done") { amir.partner?.isDone(water.id, today) == true }
    }

    @Test fun nudgeSpamIsLimitedAndCountTapsBatch() {
        val cloud = FakeCloud()
        val amir = phone(cloud, "t_sa")
        main { amir.chooseIdentity("amir") }
        main { amir.createHousehold() }
        idle(amir)
        var sent = 0
        main { repeat(20) { if (amir.sendNudge("nudge")) sent++ } }
        assertEquals(1, sent)
        main { assertTrue(amir.sendNudge("cheer")) }
        // 40 quick taps on a count habit end as one correct number in the cloud, with few uploads.
        val water = amir.my.habits.first { it.isCount }
        val before = cloud.pushes.get()
        main { repeat(40) { amir.addCount(water.id, today, +1) } }
        idle(amir)
        waitFor("cloud has 40") { cloud.doc(amir.household, "amir")?.count(water, today) == 40 }
        assertTrue("uploads were batched", cloud.pushes.get() - before <= 3)
        assertTrue(cloud.doc(amir.household, "amir")!!.isDone(water.id, today))
        // Lowering the goal below what's logged keeps it done; raising it above un-ticks it.
        main { amir.saveHabit(water.copy(target = 50)) }
        assertFalse(amir.my.isDone(water.id, today))
        main { amir.addCount(water.id, today, -1) }
        assertEquals(39, amir.my.count(water, today))
    }

    @Test fun switchingNameResetsNudgeMarker() {
        val cloud = FakeCloud()
        val a = phone(cloud, "t_sw")
        main { a.chooseIdentity("amir"); a.createHousehold() }
        idle(a)
        ctx.getSharedPreferences("t_sw", Context.MODE_PRIVATE).edit().putLong("seen_nudge_at", 123).commit()
        main { a.switchIdentity() }
        assertTrue(ctx.getSharedPreferences("t_sw", Context.MODE_PRIVATE).getLong("seen_nudge_at", 0) != 123L)
    }

    @Test fun reinstallRestoresButSecondPhoneWithSameNameIsBlocked() {
        val cloud = FakeCloud()
        val old = phone(cloud, "t_old")
        main { old.chooseIdentity("amir") }
        var code = ""
        main { code = old.createHousehold() }
        val h = old.my.habits.first()
        main { old.toggle(h.id, today); old.saveHabit(Habit.new("Walk", "🚶", 3)) }
        idle(old)
        // New phone (or reinstall) set up as Amir with the same code: restores Amir's habits and ticks.
        val fresh = phone(cloud, "t_new")
        main { fresh.chooseIdentity("amir"); assertTrue(fresh.joinHousehold(code)) }
        waitFor("restore") { fresh.my.habits.any { it.name == "Walk" } && fresh.my.isDone(h.id, today) }
        idle(fresh)
        // The old phone keeps editing: it must not overwrite, and must warn instead.
        val saved = cloud.doc(code, "amir")
        main { old.toggle(old.my.habits[2].id, today) }
        idle(old)
        assertTrue("old phone warned", old.nameConflict)
        assertEquals(saved?.done, cloud.doc(code, "amir")?.done)
    }

    @Test fun switchingNameNeverOverwritesPartner() {
        val cloud = FakeCloud()
        val amir = phone(cloud, "t_sa")
        val fatima = phone(cloud, "t_sf")
        main { amir.chooseIdentity("amir"); fatima.chooseIdentity("fatima") }
        var code = ""
        main { code = fatima.createHousehold() }
        main { fatima.toggle(fatima.my.habits[0].id, today) }
        idle(fatima)
        main { amir.joinHousehold(code) }
        idle(amir)
        val fatimasCloud = cloud.doc(code, "fatima")
        main { amir.switchIdentity() } // Amir's phone wrongly switched to Fatima
        idle(amir)
        assertTrue(amir.nameConflict)
        assertEquals(fatimasCloud, cloud.doc(code, "fatima"))
    }

    @Test fun badCodesAndLeaving() {
        val cloud = FakeCloud()
        val a = phone(cloud, "t_codes")
        main { a.chooseIdentity("fatima") }
        main {
            assertFalse(a.joinHousehold(""))
            assertFalse(a.joinHousehold("hello"))
            assertFalse(a.joinHousehold("abcd-efgh-jkmn"))
            assertFalse(a.syncEnabled)
            assertTrue(a.joinHousehold("  ABCD-EFGH-JKMN-PQRS-TUVW  "))
            assertTrue(a.syncEnabled)
        }
        idle(a)
        main { a.leaveHousehold() }
        assertFalse(a.syncEnabled)
        assertNull(a.partner)
        assertEquals("", reopen(cloud, "t_codes").household)
    }

    @Test fun cloudRecordStaysSmall() {
        val h = Habit("h", "x", "🎯", 0)
        var p = PersonData("A", listOf(h), emptyMap(), 1)
        for (i in 0 until 3000) p = p.toggled("h", today.minusDays(i.toLong()))
        val up = p.forUpload(today)
        assertTrue(up.done.size in 400..401)
        assertNotNull(up.done[today.toString()])
        assertTrue(up.toJson().toString().length < 50_000)
    }

    // ---------- v0.8 stress QA ----------

    /** Two phones joined to the same code, each with some ticks synced. */
    private fun pair(cloud: FakeCloud, a: String, f: String): Triple<AppStore, AppStore, String> {
        val amir = phone(cloud, a)
        val fatima = phone(cloud, f)
        main { amir.chooseIdentity("amir"); fatima.chooseIdentity("fatima") }
        var code = ""
        main { code = amir.createHousehold() }
        main { assertTrue(fatima.joinHousehold(code)) }
        main { amir.toggle(amir.my.habits[0].id, today); fatima.toggle(fatima.my.habits[1].id, today) }
        idle(amir); idle(fatima)
        main { amir.syncNow(); fatima.syncNow() }
        idle(amir); idle(fatima)
        return Triple(amir, fatima, code)
    }

    @Test fun tappingDuringASlowUploadNeverShowsAnError() {
        val cloud = FakeCloud()
        val a = phone(cloud, "t_slow")
        main { a.chooseIdentity("amir"); a.createHousehold() }
        idle(a)
        cloud.latencyMs = 400
        val ids = a.my.habits.filterNot { it.isCount }.map { it.id }
        val statuses = mutableSetOf<String>()
        // Keep tapping while uploads are in flight, for ~4 seconds.
        repeat(40) { i ->
            main { a.toggle(ids[i % ids.size], today); statuses += a.syncStatus }
            Thread.sleep(100)
        }
        cloud.latencyMs = 30
        idle(a)
        waitFor("cloud matches phone") { cloud.doc(a.household, "amir")?.done == a.my.done }
        assertFalse("false error shown: $statuses", statuses.any { it.startsWith("Couldn't") })
        assertTrue(a.syncStatus, a.syncStatus.startsWith("Synced"))
    }

    @Test fun switchingNameMidSyncNeverUploadsUnderTheOldName() {
        val cloud = FakeCloud()
        val (amir, _, code) = pair(cloud, "t_ma", "t_mf")
        val fatimasCloud = cloud.doc(code, "fatima")
        cloud.latencyMs = 600
        main { amir.toggle(amir.my.habits[2].id, today) }
        waitFor("upload started") { amir.syncing }
        main { amir.switchIdentity() } // wrong button, mid-upload
        cloud.latencyMs = 30
        idle(amir); Thread.sleep(800); idle(amir)
        assertEquals("Amir", cloud.doc(code, "amir")?.name)
        assertEquals(fatimasCloud, cloud.doc(code, "fatima"))
        assertTrue(amir.nameConflict)
    }

    @Test fun stoppingSharingMidSyncStaysStopped() {
        val cloud = FakeCloud()
        val (amir, _, _) = pair(cloud, "t_la", "t_lf")
        cloud.latencyMs = 600
        main { amir.syncNow() }
        waitFor("sync started") { amir.syncing }
        main { amir.leaveHousehold() }
        cloud.latencyMs = 30
        Thread.sleep(1500); idle(amir)
        assertNull("partner came back after leaving", amir.partner)
        assertEquals("Not set up yet", amir.syncStatus)
        assertFalse(amir.syncEnabled)
    }

    @Test fun joiningAnotherCodeMidSyncDoesNotMixHouseholds() {
        val cloud = FakeCloud()
        val (amir, _, oldCode) = pair(cloud, "t_ja", "t_jf")
        cloud.latencyMs = 600
        main { amir.syncNow() }
        waitFor("sync started") { amir.syncing }
        var newCode = ""
        main { amir.leaveHousehold(); newCode = amir.createHousehold() }
        cloud.latencyMs = 30
        Thread.sleep(1500); idle(amir)
        assertNull("old household's partner shown in the new one", amir.partner)
        assertNotNull(cloud.doc(newCode, "amir"))
        assertNotNull(cloud.doc(oldCode, "fatima"))
    }

    @Test fun thisIsMyPhoneResolvesANameConflictWithoutLosingTicks() {
        val cloud = FakeCloud()
        val old = phone(cloud, "t_to")
        main { old.chooseIdentity("amir") }
        var code = ""
        main { code = old.createHousehold() }
        val h0 = old.my.habits[0]; val h1 = old.my.habits[1]
        main { old.toggle(h0.id, today) }
        idle(old)
        val other = phone(cloud, "t_tn")
        main { other.chooseIdentity("amir"); assertTrue(other.joinHousehold(code)) }
        waitFor("other restored") { other.my.isDone(h0.id, today) }
        idle(other)
        main { other.toggle(h1.id, today.minusDays(1)) } // a tick only the other phone has
        idle(other)
        main { old.toggle(old.my.habits[2].id, today) }
        idle(old)
        assertTrue(old.nameConflict)
        main { old.useThisPhoneForMe() }
        waitFor("conflict cleared") { !old.nameConflict && !old.syncing }
        val c = cloud.doc(code, "amir")!!
        assertTrue("old phone's tick kept", c.isDone(old.my.habits[2].id, today))
        assertTrue("other phone's tick kept", c.isDone(h1.id, today.minusDays(1)))
        assertEquals("no duplicate habits", old.my.habits.map { it.name }.distinct().size, old.my.habits.size)
        // Now the other phone is the one warned, and it can switch.
        main { other.toggle(h0.id, today.minusDays(2)) }
        idle(other)
        assertTrue(other.nameConflict)
    }

    @Test fun phoneClockGoingBackNeverUndoesATick() {
        val cloud = FakeCloud()
        val a = phone(cloud, "t_clock")
        main { a.chooseIdentity("amir"); a.createHousehold() }
        idle(a)
        // The clock was an hour ahead when the last upload happened, then got corrected.
        val prefs = ctx.getSharedPreferences("t_clock", Context.MODE_PRIVATE)
        val ahead = a.my.copy(updatedAt = System.currentTimeMillis() + 3_600_000)
        main { a.close() }
        prefs.edit().putString("my_data", ahead.toJson().toString()).commit()
        val b = reopen(cloud, "t_clock")
        main { b.syncNow() }; idle(b)
        // Tick while offline, then come back online: the "newer-looking" cloud copy must not win.
        cloud.offline = true
        val h = b.my.habits[3]
        main { b.toggle(h.id, today) }
        idle(b)
        cloud.offline = false
        main { b.syncNow() }; idle(b)
        assertTrue("tick undone by the older cloud copy", b.my.isDone(h.id, today))
        assertTrue(cloud.doc(b.household, "amir")!!.isDone(h.id, today))
    }

    @Test fun rotatingKeepsOneStore() {
        AppStore.resetShared()
        val one = AppStore.get(ctx)
        val two = AppStore.get(ctx)
        assertTrue(one === two)
        AppStore.resetShared()
    }

    @Test fun hammerTwoPhonesForAMinuteWorthOfTaps() {
        val cloud = FakeCloud()
        val (amir, fatima, code) = pair(cloud, "t_ha", "t_hf")
        val rnd = java.util.Random(42)
        repeat(200) {
            val who = if (rnd.nextBoolean()) amir else fatima
            main {
                val hs = who.my.habits
                val h = hs[rnd.nextInt(hs.size)]
                val d = today.minusDays(rnd.nextInt(7).toLong())
                when (rnd.nextInt(10)) {
                    0 -> who.syncNow()
                    1 -> who.addCount(hs.first { it.isCount }.id, d, if (rnd.nextBoolean()) 1 else -1)
                    2 -> who.sendNudge(if (rnd.nextBoolean()) "nudge" else "cheer")
                    else -> if (h.isCount) who.addCount(h.id, d, 1) else who.toggle(h.id, d)
                }
            }
            if (rnd.nextInt(5) == 0) Thread.sleep(40)
        }
        idle(amir); idle(fatima)
        main { amir.syncNow(); fatima.syncNow() }
        idle(amir); idle(fatima)
        main { amir.syncNow(); fatima.syncNow() }
        waitFor("both clouds match both phones") {
            cloud.doc(code, "amir")?.done == amir.my.done && cloud.doc(code, "fatima")?.done == fatima.my.done &&
                amir.partner?.done == fatima.my.done && fatima.partner?.done == amir.my.done
        }
        assertFalse(amir.nameConflict || fatima.nameConflict)
        assertTrue(amir.syncStatus, amir.syncStatus.startsWith("Synced"))
        assertTrue(fatima.syncStatus, fatima.syncStatus.startsWith("Synced"))
    }
}
