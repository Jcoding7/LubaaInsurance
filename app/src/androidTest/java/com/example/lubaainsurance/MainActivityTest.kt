package com.example.lubaainsurance

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@LargeTest
class MainActivityTest {

    @Test
    fun launchMainActivity_andVerifyViewsExist() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.example.lubaainsurance", appContext.packageName)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val tvOffline = activity.findViewById<android.widget.TextView>(R.id.tvOffline)
                val tvAccuracy = activity.findViewById<android.widget.TextView>(R.id.tvAccuracy)
                val tvNavigationStatus = activity.findViewById<android.widget.TextView>(R.id.tvNavigationStatus)
                val fabMyLocation = activity.findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(R.id.fabMyLocation)
                val fabTrackingToggle = activity.findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(R.id.fabTrackingToggle)
                val fabSettings = activity.findViewById<com.google.android.material.floatingactionbutton.FloatingActionButton>(R.id.fabSettings)

                assertNotNull(tvOffline)
                assertNotNull(tvAccuracy)
                assertNotNull(tvNavigationStatus)
                assertNotNull(fabMyLocation)
                assertNotNull(fabTrackingToggle)
                assertNotNull(fabSettings)
            }
        }
    }
}
