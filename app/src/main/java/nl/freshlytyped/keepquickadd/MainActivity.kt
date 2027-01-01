package nl.freshlytyped.keepquickadd

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import nl.freshlytyped.keepquickadd.calendar.CalendarQuickAddActivity

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (AppSettings(this).onboardingCompleted) {
            startActivity(Intent(this, CalendarQuickAddActivity::class.java))
        } else {
            startActivity(Intent(this, OnboardingActivity::class.java))
        }
        finish()
    }
}
