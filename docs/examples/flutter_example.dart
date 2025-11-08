// 🚀 EJEMPLO COMPLETO DE INTEGRACIÓN FLUTTER - WASIOPERATOR
// Copia este código en tu proyecto Flutter para enviar alertas

import 'package:flutter/material.dart';
import 'package:cloud_firestore/cloud_firestore.dart';
import 'package:geolocator/geolocator.dart';
import 'package:geocoding/geocoding.dart';

// ============================================================================
// 1. SERVICIO DE ALERTAS
// ============================================================================

class WasiOperatorAlertService {
  final FirebaseFirestore _firestore = FirebaseFirestore.instance;

  /// Envía una alerta de emergencia a WasiOperator
  Future<String> sendEmergencyAlert({
    required IncidentType type,
    required Priority priority,
    required String description,
    required String userId,
    String? userName,
  }) async {
    try {
      // 1. Obtener ubicación GPS
      Position position = await _getCurrentLocation();

      // 2. Obtener dirección (opcional pero recomendado)
      String? address = await _getAddress(position.latitude, position.longitude);

      // 3. Crear el documento en Firestore
      final incidentData = {
        'type': type.value,
        'priority': priority.value,
        'status': 'pending',
        'description': description,
        'location': {
          'lat': position.latitude,
          'lng': position.longitude,
          'address': address ?? 'Dirección no disponible',
        },
        'reportedBy': userName ?? userId,
        'reportedAt': FieldValue.serverTimestamp(),
        'assignedUnitId': null,
        'resolvedAt': null,
        'notes': '',
        'images': [],
      };

      // 4. Guardar en Firestore
      DocumentReference docRef = await _firestore
          .collection('incidents')
          .add(incidentData);

      debugPrint('✅ Alerta enviada con ID: ${docRef.id}');
      return docRef.id;
    } catch (e) {
      debugPrint('❌ Error al enviar alerta: $e');
      rethrow;
    }
  }

  /// Obtiene la ubicación actual del usuario
  Future<Position> _getCurrentLocation() async {
    // Verificar si el servicio de ubicación está habilitado
    bool serviceEnabled = await Geolocator.isLocationServiceEnabled();
    if (!serviceEnabled) {
      throw LocationException('Los servicios de ubicación están deshabilitados');
    }

    // Verificar permisos
    LocationPermission permission = await Geolocator.checkPermission();
    if (permission == LocationPermission.denied) {
      permission = await Geolocator.requestPermission();
      if (permission == LocationPermission.denied) {
        throw LocationException('Permisos de ubicación denegados');
      }
    }

    if (permission == LocationPermission.deniedForever) {
      throw LocationException(
        'Permisos de ubicación denegados permanentemente. '
        'Por favor habilítalos en configuración.',
      );
    }

    // Obtener ubicación con alta precisión
    return await Geolocator.getCurrentPosition(
      desiredAccuracy: LocationAccuracy.high,
      timeLimit: Duration(seconds: 10),
    );
  }

  /// Convierte coordenadas a dirección legible
  Future<String?> _getAddress(double lat, double lng) async {
    try {
      List<Placemark> placemarks = await placemarkFromCoordinates(lat, lng);
      if (placemarks.isNotEmpty) {
        Placemark place = placemarks[0];
        return '${place.street}, ${place.locality}, ${place.country}';
      }
      return null;
    } catch (e) {
      debugPrint('⚠️ No se pudo obtener la dirección: $e');
      return null;
    }
  }
}

// ============================================================================
// 2. ENUMS Y MODELOS
// ============================================================================

enum IncidentType {
  robbery('robbery'),
  medical('medical'),
  fire('fire'),
  domestic('domestic'),
  vandalism('vandalism'),
  suspicious('suspicious'),
  other('other');

  final String value;
  const IncidentType(this.value);
}

enum Priority {
  high('high'),
  medium('medium'),
  low('low');

  final String value;
  const Priority(this.value);
}

class LocationException implements Exception {
  final String message;
  LocationException(this.message);

  @override
  String toString() => message;
}

// ============================================================================
// 3. WIDGET DE BOTÓN DE EMERGENCIA
// ============================================================================

class EmergencyPanicButton extends StatefulWidget {
  final String userId;
  final String? userName;

  const EmergencyPanicButton({
    Key? key,
    required this.userId,
    this.userName,
  }) : super(key: key);

  @override
  State<EmergencyPanicButton> createState() => _EmergencyPanicButtonState();
}

class _EmergencyPanicButtonState extends State<EmergencyPanicButton>
    with SingleTickerProviderStateMixin {
  final WasiOperatorAlertService _alertService = WasiOperatorAlertService();
  bool _isLoading = false;
  late AnimationController _animationController;

  @override
  void initState() {
    super.initState();
    _animationController = AnimationController(
      vsync: this,
      duration: Duration(milliseconds: 1000),
    )..repeat(reverse: true);
  }

  @override
  void dispose() {
    _animationController.dispose();
    super.dispose();
  }

  Future<void> _sendAlert(IncidentType type, Priority priority, String description) async {
    setState(() => _isLoading = true);

    try {
      String incidentId = await _alertService.sendEmergencyAlert(
        type: type,
        priority: priority,
        description: description,
        userId: widget.userId,
        userName: widget.userName,
      );

      if (!mounted) return;

      // Mostrar confirmación
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Row(
            children: [
              Icon(Icons.check_circle, color: Colors.white),
              SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(
                      '✅ Alerta enviada',
                      style: TextStyle(fontWeight: FontWeight.bold),
                    ),
                    Text(
                      'Ayuda en camino. ID: ${incidentId.substring(0, 8)}',
                      style: TextStyle(fontSize: 12),
                    ),
                  ],
                ),
              ),
            ],
          ),
          backgroundColor: Colors.green,
          duration: Duration(seconds: 5),
        ),
      );

      // Mostrar diálogo de confirmación
      _showSuccessDialog();
    } on LocationException catch (e) {
      _showError('Error de ubicación', e.message);
    } catch (e) {
      _showError('Error', 'No se pudo enviar la alerta. Intenta nuevamente.');
    } finally {
      setState(() => _isLoading = false);
    }
  }

  void _showError(String title, String message) {
    if (!mounted) return;

    showDialog(
      context: context,
      builder: (context) => AlertDialog(
        title: Row(
          children: [
            Icon(Icons.error_outline, color: Colors.red),
            SizedBox(width: 10),
            Text(title),
          ],
        ),
        content: Text(message),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: Text('OK'),
          ),
        ],
      ),
    );
  }

  void _showSuccessDialog() {
    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (context) => AlertDialog(
        title: Row(
          children: [
            Icon(Icons.check_circle, color: Colors.green, size: 32),
            SizedBox(width: 10),
            Text('Alerta Enviada'),
          ],
        ),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text('Tu alerta ha sido recibida por el centro de operaciones.'),
            SizedBox(height: 16),
            Text(
              '🚓 Una unidad será asignada pronto',
              style: TextStyle(fontWeight: FontWeight.bold),
            ),
            SizedBox(height: 8),
            Text('Por favor mantente en un lugar seguro.'),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: Text('ENTENDIDO'),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        // BOTÓN PRINCIPAL DE EMERGENCIA
        GestureDetector(
          onLongPress: _isLoading
              ? null
              : () => _showEmergencyConfirmation(),
          child: AnimatedBuilder(
            animation: _animationController,
            builder: (context, child) {
              return Container(
                width: 220,
                height: 220,
                decoration: BoxDecoration(
                  color: Colors.red,
                  shape: BoxShape.circle,
                  boxShadow: [
                    BoxShadow(
                      color: Colors.red.withOpacity(0.3 + _animationController.value * 0.3),
                      blurRadius: 30,
                      spreadRadius: 10,
                    ),
                  ],
                ),
                child: Center(
                  child: _isLoading
                      ? CircularProgressIndicator(
                          color: Colors.white,
                          strokeWidth: 4,
                        )
                      : Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            Icon(
                              Icons.warning_amber_rounded,
                              size: 80,
                              color: Colors.white,
                            ),
                            SizedBox(height: 12),
                            Text(
                              'EMERGENCIA',
                              style: TextStyle(
                                color: Colors.white,
                                fontSize: 22,
                                fontWeight: FontWeight.bold,
                                letterSpacing: 2,
                              ),
                            ),
                            SizedBox(height: 8),
                            Text(
                              'Mantén presionado',
                              style: TextStyle(
                                color: Colors.white70,
                                fontSize: 12,
                              ),
                            ),
                          ],
                        ),
                ),
              );
            },
          ),
        ),

        SizedBox(height: 50),

        // BOTONES RÁPIDOS
        Text(
          'ALERTAS RÁPIDAS',
          style: TextStyle(
            fontSize: 16,
            fontWeight: FontWeight.bold,
            color: Colors.grey[700],
          ),
        ),
        SizedBox(height: 20),

        Wrap(
          spacing: 16,
          runSpacing: 16,
          alignment: WrapAlignment.center,
          children: [
            _QuickAlertButton(
              icon: Icons.local_fire_department,
              label: 'Incendio',
              color: Colors.orange,
              onTap: () => _sendAlert(
                IncidentType.fire,
                Priority.high,
                'Reporte de incendio',
              ),
              isLoading: _isLoading,
            ),
            _QuickAlertButton(
              icon: Icons.medical_services,
              label: 'Médico',
              color: Colors.blue,
              onTap: () => _sendAlert(
                IncidentType.medical,
                Priority.high,
                'Emergencia médica',
              ),
              isLoading: _isLoading,
            ),
            _QuickAlertButton(
              icon: Icons.security,
              label: 'Robo',
              color: Colors.red[700]!,
              onTap: () => _sendAlert(
                IncidentType.robbery,
                Priority.high,
                'Reporte de robo',
              ),
              isLoading: _isLoading,
            ),
            _QuickAlertButton(
              icon: Icons.remove_red_eye,
              label: 'Sospechoso',
              color: Colors.purple,
              onTap: () => _sendAlert(
                IncidentType.suspicious,
                Priority.medium,
                'Actividad sospechosa',
              ),
              isLoading: _isLoading,
            ),
          ],
        ),
      ],
    );
  }

  void _showEmergencyConfirmation() {
    showDialog(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('⚠️ Confirmar Emergencia'),
        content: Text('¿Estás seguro de que necesitas ayuda de emergencia?'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: Text('CANCELAR'),
          ),
          ElevatedButton(
            style: ElevatedButton.styleFrom(
              backgroundColor: Colors.red,
            ),
            onPressed: () {
              Navigator.pop(context);
              _sendAlert(
                IncidentType.other,
                Priority.high,
                'Emergencia - Botón de pánico activado',
              );
            },
            child: Text('SÍ, ENVIAR ALERTA'),
          ),
        ],
      ),
    );
  }
}

// ============================================================================
// 4. WIDGET DE BOTÓN RÁPIDO
// ============================================================================

class _QuickAlertButton extends StatelessWidget {
  final IconData icon;
  final String label;
  final Color color;
  final VoidCallback onTap;
  final bool isLoading;

  const _QuickAlertButton({
    Key? key,
    required this.icon,
    required this.label,
    required this.color,
    required this.onTap,
    required this.isLoading,
  }) : super(key: key);

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      onTap: isLoading ? null : onTap,
      child: Opacity(
        opacity: isLoading ? 0.5 : 1.0,
        child: Column(
          children: [
            Container(
              width: 80,
              height: 80,
              decoration: BoxDecoration(
                color: color,
                shape: BoxShape.circle,
                boxShadow: [
                  BoxShadow(
                    color: color.withOpacity(0.4),
                    blurRadius: 10,
                    spreadRadius: 2,
                  ),
                ],
              ),
              child: Icon(icon, size: 40, color: Colors.white),
            ),
            SizedBox(height: 8),
            Text(
              label,
              style: TextStyle(
                fontSize: 13,
                fontWeight: FontWeight.w600,
                color: Colors.grey[800],
              ),
            ),
          ],
        ),
      ),
    );
  }
}

// ============================================================================
// 5. EJEMPLO DE USO EN UNA PANTALLA
// ============================================================================

class EmergencyScreen extends StatelessWidget {
  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text('WasiOperator - Emergencias'),
        backgroundColor: Colors.red,
      ),
      body: SafeArea(
        child: Padding(
          padding: EdgeInsets.all(24.0),
          child: EmergencyPanicButton(
            userId: 'user_12345', // Reemplazar con ID real
            userName: 'Ana Torres', // Nombre del usuario
          ),
        ),
      ),
    );
  }
}
