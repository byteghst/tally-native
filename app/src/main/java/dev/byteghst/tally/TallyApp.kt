package dev.byteghst.tally

import android.app.Application
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class TallyApp : Application() {
    private data class Snap(
        val exams: List<Exam>,
        val deadlines: List<Deadline>,
        val examOffsets: List<Int>,
        val deadlineOffsets: List<Int>,
        val prayerDays: Map<String, Set<String>>,
        val prayerCity: String,
        val prayerFlags: Int,
        val signedIn: Boolean,
        val briefing: Int
    )

    override fun onCreate() {
        super.onCreate()
        Notifier.ensureChannels(this)
        NotifPrefs.init(this)
        Push.init(this)
        PrayerPrefs.init(this)
        Quotes.init(this)
        PopupSound.init(this)
        Store.init(this)
        Updater.init(this)
        UpdateJob.schedule(this)

        // Whenever data, reminder choices or the account change, the on-device alarms are rebuilt.
        // This also runs after a reboot, because the boot receiver starts this process.
        Store.scope.launch {
            snapshotFlow {
                Snap(
                    Store.exams, Store.deadlines, NotifPrefs.exam, NotifPrefs.deadline,
                    Store.prayerDays, PrayerPrefs.city, PrayerPrefs.flags, Store.signedIn,
                    (if (NotifPrefs.eveningBefore) 1 else 0) + (if (NotifPrefs.morningBriefing) 2 else 0)
                )
            }.collectLatest { s ->
                delay(400)
                Reminders.sync(this@TallyApp, s.exams, s.deadlines, s.prayerDays)
            }
        }

        // Register this phone for push as soon as there is an account, and upload the reminder choices.
        Store.scope.launch {
            snapshotFlow { Store.signedIn }.collectLatest { signedIn ->
                if (signedIn) {
                    Push.registerSoon()
                    NotifPrefs.upload()
                }
            }
        }
    }
}
