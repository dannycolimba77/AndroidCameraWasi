# Guía de Integración - App Flutter → WasiOperator

## Descripción General

Esta guía explica cómo tu app móvil Flutter debe enviar alertas a Firestore para que aparezcan en tiempo real en el dashboard web de WasiOperator.

---

## 📋 Estructura de Datos en Firestore

### Colección: `incidents`

Cada alerta se debe guardar como un documento en la colección `incidents` con la siguiente estructura:

```json
{
  "id": "auto-generated-by-firestore",
  "type": "robbery" | "medical" | "fire" | "domestic" | "vandalism" | "suspicious" | "other",
  "priority": "high" | "medium" | "low",
  "status": "pending",
  "description": "Descripción detallada del incidente",
  "location": {
    "lat": -0.1807,
    "lng": -78.4678,
    "address": "Av. 6 de Diciembre y Eloy Alfaro, Quito"
  },
  "reportedBy": "nombre_del_usuario o user_id",
  "reportedAt": "2024-01-15T10:30:00Z",
  "assignedUnitId": null,
  "resolvedAt": null,
  "notes": "",
  "images": []
}
```

### Campos Requeridos

| Campo | Tipo | Descripción | Ejemplo |
|-------|------|-------------|---------|
| `type` | String | Tipo de incidente | `"robbery"`, `"medical"`, `"fire"`, `"domestic"`, `"vandalism"`, `"suspicious"`, `"other"` |
| `priority` | String | Nivel de urgencia | `"high"`, `"medium"`, `"low"` |
| `status` | String | Estado inicial (siempre "pending") | `"pending"` |
| `description` | String | Descripción del incidente | `"Robo en progreso, 2 sospechosos armados"` |
| `location.lat` | Number | Latitud GPS del usuario | `-0.1807` |
| `location.lng` | Number | Longitud GPS del usuario | `-78.4678` |
| `location.address` | String (opcional) | Dirección legible | `"Av. 6 de Diciembre y Eloy Alfaro"` |
| `reportedBy` | String | Identificador del usuario | `"user_12345"` o `"Ana Torres"` |
| `reportedAt` | Timestamp | Fecha y hora del reporte | Firebase Timestamp |

### Campos Opcionales

| Campo | Tipo | Descripción |
|-------|------|-------------|
| `images` | Array[String] | URLs de imágenes subidas a Firebase Storage |
| `notes` | String | Notas adicionales |

---

## 🔥 Implementación en Flutter

### 1. Configuración de Firebase

Asegúrate de tener Firebase configurado en tu proyecto Flutter:

```yaml
# pubspec.yaml
dependencies:
  firebase_core: ^2.24.2
  cloud_firestore: ^4.13.6
  geolocator: ^10.1.0
  geocoding: ^2.1.1
```

### 2. Modelo de Datos (Dart)

Crea un modelo para el incidente:

```dart
// lib/models/incident_model.dart
import 'package:cloud_firestore/cloud_firestore.dart';

class IncidentModel {
  final String type;
  final String priority;
  final String description;
  final Location location;
  final String reportedBy;
  final DateTime reportedAt;

  IncidentModel({
    required this.type,
    required this.priority,
    required this.description,
    required this.location,
    required this.reportedBy,
    required this.reportedAt,
  });

  Map<String, dynamic> toFirestore() {
    return {
      'type': type,
      'priority': priority,
      'status': 'pending',
      'description': description,
      'location': {
        'lat': location.lat,
        'lng': location.lng,
        'address': location.address,
      },
      'reportedBy': reportedBy,
      'reportedAt': Timestamp.fromDate(reportedAt),
      'assignedUnitId': null,
      'resolvedAt': null,
      'notes': '',
      'images': [],
    };
  }
}

class Location {
  final double lat;
  final double lng;
  final String? address;

  Location({
    required this.lat,
    required this.lng,
    this.address,
  });
}
```

### 3. Servicio de Alertas

Crea un servicio para enviar alertas:

```dart
// lib/services/alert_service.dart
import 'package:cloud_firestore/cloud_firestore.dart';
import 'package:geolocator/geolocator.dart';
import 'package:geocoding/geocoding.dart';
import '../models/incident_model.dart';

class AlertService {
  final FirebaseFirestore _firestore = FirebaseFirestore.instance;

  /// Envía una alerta a Firestore
  Future<String> sendAlert({
    required String type,
    required String priority,
    required String description,
    required String userId,
  }) async {
    try {
      // 1. Obtener ubicación actual del usuario
      Position position = await _getCurrentLocation();

      // 2. Obtener dirección (opcional, pero recomendado)
      String? address = await _getAddressFromCoordinates(
        position.latitude,
        position.longitude,
      );

      // 3. Crear el modelo del incidente
      final incident = IncidentModel(
        type: type,
        priority: priority,
        description: description,
        location: Location(
          lat: position.latitude,
          lng: position.longitude,
          address: address,
        ),
        reportedBy: userId,
        reportedAt: DateTime.now(),
      );

      // 4. Guardar en Firestore
      DocumentReference docRef = await _firestore
          .collection('incidents')
          .add(incident.toFirestore());

      print('✅ Alerta enviada: ${docRef.id}');
      return docRef.id;
    } catch (e) {
      print('❌ Error al enviar alerta: $e');
      rethrow;
    }
  }

  /// Obtiene la ubicación actual del usuario
  Future<Position> _getCurrentLocation() async {
    bool serviceEnabled = await Geolocator.isLocationServiceEnabled();
    if (!serviceEnabled) {
      throw Exception('Los servicios de ubicación están deshabilitados');
    }

    LocationPermission permission = await Geolocator.checkPermission();
    if (permission == LocationPermission.denied) {
      permission = await Geolocator.requestPermission();
      if (permission == LocationPermission.denied) {
        throw Exception('Permisos de ubicación denegados');
      }
    }

    if (permission == LocationPermission.deniedForever) {
      throw Exception('Permisos de ubicación denegados permanentemente');
    }

    return await Geolocator.getCurrentPosition(
      desiredAccuracy: LocationAccuracy.high,
    );
  }

  /// Convierte coordenadas a dirección legible
  Future<String?> _getAddressFromCoordinates(
    double latitude,
    double longitude,
  ) async {
    try {
      List<Placemark> placemarks = await placemarkFromCoordinates(
        latitude,
        longitude,
      );

      if (placemarks.isNotEmpty) {
        Placemark place = placemarks[0];
        return '${place.street}, ${place.locality}';
      }
      return null;
    } catch (e) {
      print('Error al obtener dirección: $e');
      return null;
    }
  }
}
```

### 4. UI - Botón de Pánico

Ejemplo de cómo implementar un botón de alerta:

```dart
// lib/screens/home_screen.dart
import 'package:flutter/material.dart';
import '../services/alert_service.dart';

class EmergencyButton extends StatefulWidget {
  @override
  _EmergencyButtonState createState() => _EmergencyButtonState();
}

class _EmergencyButtonState extends State<EmergencyButton> {
  final AlertService _alertService = AlertService();
  bool _isLoading = false;

  Future<void> _sendEmergencyAlert(String type, String priority) async {
    setState(() => _isLoading = true);

    try {
      await _alertService.sendAlert(
        type: type,
        priority: priority,
        description: 'Alerta de emergencia enviada desde la app',
        userId: 'user_12345', // Reemplazar con ID real del usuario
      );

      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text('✅ Alerta enviada. Ayuda en camino.'),
          backgroundColor: Colors.green,
        ),
      );
    } catch (e) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text('❌ Error: $e'),
          backgroundColor: Colors.red,
        ),
      );
    } finally {
      setState(() => _isLoading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        // Botón de Emergencia Principal
        GestureDetector(
          onTap: _isLoading
              ? null
              : () => _sendEmergencyAlert('robbery', 'high'),
          child: Container(
            width: 200,
            height: 200,
            decoration: BoxDecoration(
              color: Colors.red,
              shape: BoxShape.circle,
              boxShadow: [
                BoxShadow(
                  color: Colors.red.withOpacity(0.5),
                  blurRadius: 20,
                  spreadRadius: 5,
                ),
              ],
            ),
            child: Center(
              child: _isLoading
                  ? CircularProgressIndicator(color: Colors.white)
                  : Column(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        Icon(Icons.warning, size: 60, color: Colors.white),
                        SizedBox(height: 10),
                        Text(
                          'EMERGENCIA',
                          style: TextStyle(
                            color: Colors.white,
                            fontSize: 18,
                            fontWeight: FontWeight.bold,
                          ),
                        ),
                      ],
                    ),
            ),
          ),
        ),

        SizedBox(height: 40),

        // Botones de Emergencia Específicos
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceEvenly,
          children: [
            _buildQuickAlertButton(
              icon: Icons.local_fire_department,
              label: 'Incendio',
              color: Colors.orange,
              onTap: () => _sendEmergencyAlert('fire', 'high'),
            ),
            _buildQuickAlertButton(
              icon: Icons.medical_services,
              label: 'Médico',
              color: Colors.blue,
              onTap: () => _sendEmergencyAlert('medical', 'high'),
            ),
            _buildQuickAlertButton(
              icon: Icons.remove_red_eye,
              label: 'Sospechoso',
              color: Colors.purple,
              onTap: () => _sendEmergencyAlert('suspicious', 'medium'),
            ),
          ],
        ),
      ],
    );
  }

  Widget _buildQuickAlertButton({
    required IconData icon,
    required String label,
    required Color color,
    required VoidCallback onTap,
  }) {
    return GestureDetector(
      onTap: _isLoading ? null : onTap,
      child: Column(
        children: [
          Container(
            width: 70,
            height: 70,
            decoration: BoxDecoration(
              color: color,
              shape: BoxShape.circle,
            ),
            child: Icon(icon, size: 35, color: Colors.white),
          ),
          SizedBox(height: 5),
          Text(label, style: TextStyle(fontSize: 12)),
        ],
      ),
    );
  }
}
```

---

## 🌐 Reglas de Seguridad de Firestore

Configura las reglas de seguridad en Firebase Console:

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {

    // Incidents collection
    match /incidents/{incidentId} {
      // Usuarios autenticados pueden crear alertas
      allow create: if request.auth != null;

      // Solo operadores pueden leer y actualizar
      allow read, update: if request.auth != null &&
        request.auth.token.role == 'operator';

      // No se permite eliminar
      allow delete: if false;
    }

    // Units collection (solo lectura para usuarios)
    match /units/{unitId} {
      allow read: if request.auth != null;
      allow write: if request.auth != null &&
        request.auth.token.role == 'operator';
    }
  }
}
```

---

## 🔄 Flujo Completo

```mermaid
sequenceDiagram
    participant User as Usuario (App Flutter)
    participant GPS as GPS Device
    participant Firestore as Firestore DB
    participant WebApp as WasiOperator Web

    User->>GPS: Solicitar ubicación
    GPS-->>User: Coordenadas (lat, lng)
    User->>Firestore: Crear documento en 'incidents'
    Firestore-->>WebApp: Real-time listener detecta cambio
    WebApp->>WebApp: Agregar marcador en mapa
    WebApp->>WebApp: Mostrar en lista de alertas
    WebApp->>WebApp: Notificación sonora/visual
```

---

## 📊 Tipos de Incidentes Soportados

| Tipo | Descripción | Emoji | Color |
|------|-------------|-------|-------|
| `robbery` | Robo en progreso | 🔫 | Rojo |
| `medical` | Emergencia médica | 🏥 | Azul |
| `fire` | Incendio | 🔥 | Naranja |
| `domestic` | Violencia doméstica | ⚠️ | Amarillo |
| `vandalism` | Vandalismo | 🔨 | Morado |
| `suspicious` | Actividad sospechosa | 👁️ | Gris |
| `other` | Otro tipo de emergencia | ⚠️ | Gris |

---

## 🧪 Prueba de Integración

### Script de Prueba (Dart)

```dart
void testAlertIntegration() async {
  final alertService = AlertService();

  // Enviar alerta de prueba
  try {
    String incidentId = await alertService.sendAlert(
      type: 'robbery',
      priority: 'high',
      description: 'PRUEBA: Robo reportado en la zona',
      userId: 'test_user_001',
    );

    print('✅ Alerta de prueba enviada con ID: $incidentId');
  } catch (e) {
    print('❌ Error en prueba: $e');
  }
}
```

### Verificación en Web

1. Abre el dashboard de WasiOperator
2. Ejecuta el script de prueba en Flutter
3. Verifica que:
   - ✅ Aparezca un marcador en el mapa
   - ✅ Se muestre en la lista de alertas (panel derecho)
   - ✅ El emoji y color sean correctos
   - ✅ La ubicación sea precisa

---

## 🚨 Consideraciones Importantes

### 1. **Permisos de Ubicación**
- Solicita permisos al usuario antes de enviar alertas
- Maneja los casos de rechazo de permisos

### 2. **Precisión GPS**
- Usa `LocationAccuracy.high` para obtener la mejor precisión
- Considera el timeout si la ubicación tarda mucho

### 3. **Manejo de Errores**
- Valida que el usuario tenga internet
- Muestra mensajes claros al usuario
- Implementa reintentos en caso de fallo

### 4. **Privacidad**
- Solo envía la ubicación cuando el usuario presione el botón
- No rastrees ubicación en segundo plano sin consentimiento

### 5. **Testing**
- Prueba en diferentes ubicaciones
- Verifica que las coordenadas sean correctas
- Simula casos de error (sin GPS, sin internet)

---

## 📞 Soporte

Para más información o dudas sobre la integración:
- Revisa la documentación de Firebase: https://firebase.google.com/docs/flutter
- Consulta ejemplos en: `/docs/examples/`

---

## 🔄 Actualizaciones Futuras

Próximas funcionalidades planeadas:
- [ ] Subida de imágenes/videos
- [ ] Chat en tiempo real con operador
- [ ] Tracking de estado de la unidad asignada
- [ ] Notificaciones push cuando llegue ayuda
- [ ] Historial de alertas del usuario
