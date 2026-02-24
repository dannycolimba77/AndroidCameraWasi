package com.wasiprotect.camerawasi.views

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.viewpager2.widget.ViewPager2
import com.wasiprotect.camerawasi.R
import com.wasiprotect.camerawasi.databinding.FragmentOnboardingBinding
import com.wasiprotect.camerawasi.MainActivity

class OnboardingFragment : Fragment() {

    private var _binding: FragmentOnboardingBinding? = null
    private val binding get() = _binding!!

    private lateinit var adapter: OnboardingAdapter

    // Flag para saber si antes ya se había pedido permisos (se lee antes de lanzar)
    private var wasRequestedBeforeFlag: Boolean = false

    private val preferencesName = "app_prefs"
    private val PREF_PERMISSIONS_WAS_REQUESTED = "permissions_was_requested"

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        // Marcar que ya pedimos permisos al menos una vez
        try {
            val prefs = requireContext().getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(PREF_PERMISSIONS_WAS_REQUESTED, true).apply()
        } catch (_: Exception) { }

        // Verificar permisos necesarios
        val cameraGranted = results[Manifest.permission.CAMERA] == true
        val audioGranted = results[Manifest.permission.RECORD_AUDIO] == true
        val fineLocation = results[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseLocation = results[Manifest.permission.ACCESS_COARSE_LOCATION] == true

        val allGranted = cameraGranted && audioGranted && (fineLocation || coarseLocation)
        if (allGranted) {
            // Navegar al DetectionFragment dentro del NavHost y luego cerrar este OnboardingFragment
            try {
                (activity as? MainActivity)?.navigateFromOnboardingToDetection()
            } catch (_: Exception) { /* ignore */ }

            markOnboardingCompletedAndClose()
            return@registerForActivityResult
        }

        // Determinar permisos denegados
        val denied = results.filterValues { it != true }.keys.toList()

        // Detectar si hay denegación permanente: shouldShowRequestPermissionRationale == false
        // y ya se había pedido antes (wasRequestedBeforeFlag == true)
        var permanentDenied = false
        var canRequestAgain = false

        for (perm in denied) {
            val grantedNow = ContextCompat.checkSelfPermission(requireContext(), perm) == PackageManager.PERMISSION_GRANTED
            if (!grantedNow) {
                val shouldShow = shouldShowRequestPermissionRationale(perm)
                if (!shouldShow && wasRequestedBeforeFlag) {
                    // Ya se pidió antes y ahora shouldShow == false => permanente
                    permanentDenied = true
                } else {
                    // either shouldShow == true (user denied but can be asked again)
                    // or it's the first time (wasRequestedBeforeFlag == false) -> allow re-request
                    canRequestAgain = true
                }
            }
        }

        if (permanentDenied) {
            // Mostrar diálogo para abrir ajustes o cancelar
            AlertDialog.Builder(requireContext())
                .setTitle("Permisos denegados")
                .setMessage("Algunos permisos fueron denegados permanentemente. Abre los ajustes para habilitarlos o cancela.")
                .setPositiveButton("Abrir ajustes") { _, _ -> openAppSettings() }
                .setNegativeButton("Cancelar", null)
                .show()
            return@registerForActivityResult
        }

        if (canRequestAgain) {
            // Mostrar diálogo para reintentar solicitud de permisos
            AlertDialog.Builder(requireContext())
                .setTitle("Permisos necesarios")
                .setMessage("La aplicación necesita permisos para funcionar correctamente. ¿Deseas intentar solicitar los permisos nuevamente?")
                .setPositiveButton("Reintentar") { _, _ -> requestNeededPermissions() }
                .setNegativeButton("Cancelar", null)
                .show()
            return@registerForActivityResult
        }

        // Fallback: informar y permanecer en la última página para que el usuario actúe.
        Toast.makeText(requireContext(), "Faltan permisos para continuar.", Toast.LENGTH_LONG).show()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentOnboardingBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val pages = listOf(
            OnboardingPage("Bienvenido a CameraWasi", "Una alternativa tecnológica para proteger a la comunidad de la inseguridad", false),
            OnboardingPage(
                "Características",
                // Descripción resumida y mejor redactada para la segunda página
                "• Detecta anomalías relacionadas con armas de fuego y armas blancas\n" +
                "• Reconoce movimientos corporales asociados a situaciones de riesgo\n" +
                "• Valida eventos para reducir falsos positivos y mejorar la precisión\n" +
                "• Envía alertas inmediatas a dispositivos WasiProtect cercanos\n" +
                "• Guarda evidencia automáticamente (video y fotos)",
                false
            ),
            OnboardingPage("Permisos", "Para el correcto funcionamiento necesitamos cámara, audio y ubicación.", true)
        )

        adapter = OnboardingAdapter(pages) { position ->
            if (position < pages.size - 1) {
                binding.viewPager.currentItem = position + 1
            } else {
                // Antes de lanzar la petición, leemos si se pidió anteriormente
                wasRequestedBeforeFlag = try {
                    val prefs = requireContext().getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
                    prefs.getBoolean(PREF_PERMISSIONS_WAS_REQUESTED, false)
                } catch (_: Exception) { false }

                requestNeededPermissions()
            }
        }

        binding.viewPager.adapter = adapter
        binding.viewPager.orientation = ViewPager2.ORIENTATION_HORIZONTAL

        // Si ya tiene todos los permisos, ir directo al DetectionFragment
        if (hasAllNeededPermissions()) {
            try {
                (activity as? MainActivity)?.navigateFromOnboardingToDetection()
            } catch (_: Exception) { }
            markOnboardingCompletedAndClose()
            return
        }

        //markOnboardingCompletedAndClose()
    }

    private fun requestNeededPermissions() {
        val toRequest = mutableListOf<String>()
        val ctx = requireContext()
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            toRequest.add(Manifest.permission.CAMERA)
        }
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toRequest.add(Manifest.permission.RECORD_AUDIO)
        }
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            toRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
            toRequest.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }

        if (toRequest.isEmpty()) {
            // Ya tiene permisos necesarios -> navegar y cerrar onboarding
            try {
                (activity as? MainActivity)?.navigateFromOnboardingToDetection()
            } catch (_: Exception) { }
            markOnboardingCompletedAndClose()
            return
        }

        // Lanzar petición
        permissionsLauncher.launch(toRequest.toTypedArray())
    }

    // Nueva función: comprueba que cámara, audio y ubicación (fine o coarse) estén concedidos
    private fun hasAllNeededPermissions(): Boolean {
        val ctx = requireContext()
        val cameraGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val audioGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val fineLocation = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarseLocation = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        return cameraGranted && audioGranted && (fineLocation || coarseLocation)
    }

    private fun openAppSettings() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${requireActivity().packageName}"))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(context, "No se pudo abrir los ajustes de la aplicación.", Toast.LENGTH_LONG).show()
        }
    }

    private fun markOnboardingCompletedAndClose() {
        try {
            val prefs = requireContext().getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            prefs.edit().putBoolean("onboarding_completed", true).apply()
        } catch (_: Exception) { }

        // Intent: navegar (ya invocado antes si aplica) y remover este fragment encima del NavHost
        try {
            parentFragmentManager.beginTransaction().remove(this@OnboardingFragment).commitAllowingStateLoss()
        } catch (_: Exception) {
            // fallback: intentar detach si remove falla
            try {
                parentFragmentManager.beginTransaction().detach(this@OnboardingFragment).commitAllowingStateLoss()
            } catch (_: Exception) { }
        }
    }

    override fun onDestroyView() {
        _binding = null
        super.onDestroyView()
    }

    data class OnboardingPage(val title: String, val description: String, val isLast: Boolean)
}
