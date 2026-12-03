package com.isene.watchit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.isene.watchit.ui.WatchitApp
import com.isene.watchit.ui.theme.WatchitTheme
import com.isene.watchit.viewmodel.WatchitViewModel

class MainActivity : ComponentActivity() {
    private val vm: WatchitViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            WatchitTheme { WatchitApp(vm) }
        }
        // Once a start: offers a newer version when the list has one.
        com.isene.update.Update.check(this)
    }

    /** Syncthing drops a new ratings file in without telling anyone, so
     *  re-read the shared folder whenever we come back to the front. */
    override fun onResume() {
        super.onResume()
        vm.reloadRatings()
    }
}
