package app.lenslift

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.lenslift.ui.LensliftApp
import app.lenslift.ui.LensliftTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // LensliftApp asks for local network access and notifications at launch.
        setContent { LensliftTheme { LensliftApp() } }
    }
}
