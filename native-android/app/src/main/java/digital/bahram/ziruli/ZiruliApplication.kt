package digital.bahram.ziruli

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

class ZiruliApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initializeFirebase(this)
    }

    companion object {
        fun initializeFirebase(context: android.content.Context) {
            if (BuildConfig.FIREBASE_APP_ID.isBlank() ||
                BuildConfig.FIREBASE_API_KEY.isBlank() ||
                BuildConfig.FIREBASE_PROJECT_ID.isBlank() ||
                BuildConfig.FIREBASE_SENDER_ID.isBlank()
            ) return
            if (FirebaseApp.getApps(context).isNotEmpty()) return
            val options = FirebaseOptions.Builder()
                .setApplicationId(BuildConfig.FIREBASE_APP_ID)
                .setApiKey(BuildConfig.FIREBASE_API_KEY)
                .setProjectId(BuildConfig.FIREBASE_PROJECT_ID)
                .setGcmSenderId(BuildConfig.FIREBASE_SENDER_ID)
                .build()
            FirebaseApp.initializeApp(context, options)
        }
    }
}
