package com.example.camerawasi.views

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import androidx.navigation.findNavController
import com.example.camerawasi.R

private val PERMISSIONS_REQUIRED = arrayOf(Manifest.permission.CAMERA)
/**
 * A simple [Fragment] subclass that requests all the necessary permissions from the user.
 * Once all permissions are granted, it navigates to the [CameraFragment].
 */
class PermissionFragment : Fragment() {

    private val PERMISSIONS_REQUIRED = arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.RECORD_AUDIO,
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    private val requestMultiplePermissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){ permissions ->
            val allPermissionsGranted = permissions.all { it.value }

            if (allPermissionsGranted) {
                Toast.makeText(context, "Todos los permisos fueron concedidos", Toast.LENGTH_LONG).show()
                navigateToCamera()
            } else {
                Toast.makeText(context, "Algunos permisos fueron denegados", Toast.LENGTH_LONG).show()
                // TODO: Mostrar un diálogo explicando al usuario sobre los permisos necesarios
            }
        }



    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (hasPermissions(requireContext())) {
            navigateToCamera()
        } else {
            // Si falta al menos un permiso, lanzamos la solicitud para todos
            requestMultiplePermissionsLauncher.launch(PERMISSIONS_REQUIRED)
        }
    }

    private fun navigateToCamera() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val action = PermissionFragmentDirections.actionPermissionFragmentToDetectionFragment()
                requireActivity().findNavController(R.id.fragment_container).navigate(action)
            }
        }
    }

    companion object {
        fun hasPermissions(context: Context) = PERMISSIONS_REQUIRED.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }
}