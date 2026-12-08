package dev.byteghst.tally

/**
 * Firebase settings for push notifications, copied from google-services.json of the Android app
 * `dev.byteghst.tally` in the Firebase project below. Push stays off (the app still works, reminders
 * still fire from on-device alarms) until APP_ID and API_KEY are filled in.
 */
object FirebaseConfig {
    const val PROJECT_ID = "tally-exam-tracker-26e62"
    const val SENDER_ID = "314572258636"
    const val APP_ID = ""
    const val API_KEY = ""

    val enabled: Boolean get() = APP_ID.isNotEmpty() && API_KEY.isNotEmpty()
}
