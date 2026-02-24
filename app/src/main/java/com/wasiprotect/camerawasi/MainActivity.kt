package com.wasiprotect.camerawasi

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.commit
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import com.wasiprotect.camerawasi.databinding.ActivityMainBinding
import com.wasiprotect.camerawasi.views.OnboardingFragment

class MainActivity : AppCompatActivity() {

    private lateinit var activityMainBinding: ActivityMainBinding
    private lateinit var navController: NavController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        activityMainBinding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(activityMainBinding.root)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.fragment_container) as NavHostFragment
        navController = navHostFragment.navController

        // Mostrar Onboarding si no se completó
        val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)
        val onboardingCompleted = prefs.getBoolean("onboarding_completed", false)
        if (!onboardingCompleted) {
            try {
                // Ajusta R.id.fragment_container al id de tu NavHostFragment / contenedor si es distinto
                supportFragmentManager.commit {
                    add(R.id.fragment_container, OnboardingFragment(), "onboarding_fragment")
                }
            } catch (_: Exception) { /* safe fallback */ }
        }

        // Function to initialize Amplify framework (AWS)
        /*try {
            Amplify.addPlugin(AWSCognitoAuthPlugin())
            Amplify.addPlugin(AWSS3StoragePlugin())
            Amplify.configure(applicationContext)
            Log.i("AmplifyInit", "Amplify initialized successfully")
        } catch (error: AmplifyException) {
            Log.e("AmplifyInit", "Error initializing Amplify", error)
        }*/
    }

    // Nuevo: permitir que el Onboarding solicite navegación al NavHost hacia Detection
    fun navigateFromOnboardingToDetection() {
        try {
            // Usa la acción definida en nav_graph.xml
            navController.navigate(R.id.action_onboardingFragment_to_detectionFragment)
        } catch (e: Exception) {
            // safe fallback si algo falla con la navegación
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        return navController.navigateUp() || super.onSupportNavigateUp()
    }
}