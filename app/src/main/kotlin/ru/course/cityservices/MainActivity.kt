package ru.course.cityservices

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import ru.course.cityservices.app.CityServicesApplication
import ru.course.cityservices.ui.AppViewModel
import ru.course.cityservices.ui.theme.CityServicesTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as CityServicesApplication).container
        setContent {
            CityServicesTheme {
                val root: AppViewModel = viewModel(factory = container.rootFactory)
                CityServicesApp(root, container.screenFactories)
            }
        }
    }
}
