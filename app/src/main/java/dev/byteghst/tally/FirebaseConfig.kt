package dev.byteghst.tally

/**
 * Firebase settings for push notifications, copied from google-services.json of the Android app
 * `dev.byteghst.tally` in the Firebase project below. If APP_ID or API_KEY is ever empty, push stays off
 * (the app still works and reminders still fire from on-device alarms).
 */
object FirebaseConfig {
    const val PROJECT_ID = "tally-exam-tracker-26e62"
    const val SENDER_ID = "314572258636"
    const val APP_ID = "1:314572258636:android:4069fbe7d5d4a5ba10e3e9"
    const val API_KEY = "AIzaSyAUwE7u_lGE7nOyKxpNk3jtRNw7ypxszqE"

    val enabled: Boolean get() = APP_ID.isNotEmpty() && API_KEY.isNotEmpty()
}
