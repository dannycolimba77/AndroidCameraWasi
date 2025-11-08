# 🆘 Guía Simple - Botón SOS

## Descripción

Esta es la integración más simple posible: un botón SOS que envía **solo** la ubicación del usuario y sus datos básicos.

---

## 📊 Estructura de Datos Mínima

### Solo 5 campos requeridos:

```json
{
  "location": {
    "lat": -0.1807,
    "lng": -78.4678
  },
  "reportedBy": "Ana Torres",
  "userCedula": "1234567890",
  "reportedAt": "2024-01-15T10:30:00Z"
}
```

### El sistema agregará automáticamente:

```json
{
  "type": "other",
  "priority": "high",
  "status": "pending",
  "description": "Botón SOS activado"
}
```

---

## 🚀 Código Flutter (Super Simple)

### 1. Dependencias Mínimas

```yaml
# pubspec.yaml
dependencies:
  firebase_core: ^2.24.2
  cloud_firestore: ^4.13.6
  geolocator: ^10.1.0
```

### 2. Código Completo

```dart
import 'package:flutter/material.dart';
import 'package:cloud_firestore/cloud_firestore.dart';
import 'package:geolocator/geolocator.dart';

class SOSButton extends StatefulWidget {
  final String userName;
  final String userCedula;

  const SOSButton({
    required this.userName,
    required this.userCedula,
  });

  @override
  State<SOSButton> createState() => _SOSButtonState();
}

class _SOSButtonState extends State<SOSButton> {
  final FirebaseFirestore _firestore = FirebaseFirestore.instance;
  bool _sending = false;

  /// Envía alerta SOS simple
  Future<void> _sendSOS() async {
    setState(() => _sending = true);

    try {
      // 1. Obtener ubicación
      Position position = await _getLocation();

      // 2. Enviar a Firestore
      await _firestore.collection('incidents').add({
        'location': {
          'lat': position.latitude,
          'lng': position.longitude,
        },
        'reportedBy': widget.userName,
        'userCedula': widget.userCedula,
        'reportedAt': FieldValue.serverTimestamp(),
        // Campos automáticos
        'type': 'other',
        'priority': 'high',
        'status': 'pending',
        'description': 'Botón SOS activado',
      });

      // 3. Mostrar confirmación
      _showSuccess();
    } catch (e) {
      _showError(e.toString());
    } finally {
      setState(() => _sending = false);
    }
  }

  /// Obtiene ubicación GPS
  Future<Position> _getLocation() async {
    // Verificar permisos
    LocationPermission permission = await Geolocator.checkPermission();
    if (permission == LocationPermission.denied) {
      permission = await Geolocator.requestPermission();
    }

    if (permission == LocationPermission.deniedForever) {
      throw Exception('Permisos de ubicación denegados');
    }

    // Obtener posición
    return await Geolocator.getCurrentPosition(
      desiredAccuracy: LocationAccuracy.high,
    );
  }

  void _showSuccess() {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text('✅ SOS enviado. Ayuda en camino.'),
        backgroundColor: Colors.green,
      ),
    );

    showDialog(
      context: context,
      builder: (context) => AlertDialog(
        title: Text('🆘 SOS Enviado'),
        content: Text('Tu ubicación ha sido enviada.\nAyuda en camino.'),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: Text('OK'),
          ),
        ],
      ),
    );
  }

  void _showError(String error) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text('❌ Error: $error'),
        backgroundColor: Colors.red,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      onLongPress: _sending ? null : () {
        // Confirmar antes de enviar
        showDialog(
          context: context,
          builder: (context) => AlertDialog(
            title: Text('⚠️ Confirmar SOS'),
            content: Text('¿Necesitas ayuda de emergencia?'),
            actions: [
              TextButton(
                onPressed: () => Navigator.pop(context),
                child: Text('NO'),
              ),
              ElevatedButton(
                style: ElevatedButton.styleFrom(
                  backgroundColor: Colors.red,
                ),
                onPressed: () {
                  Navigator.pop(context);
                  _sendSOS();
                },
                child: Text('SÍ, ENVIAR SOS'),
              ),
            ],
          ),
        );
      },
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
          child: _sending
              ? CircularProgressIndicator(color: Colors.white)
              : Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Icon(Icons.sos, size: 80, color: Colors.white),
                    SizedBox(height: 10),
                    Text(
                      'SOS',
                      style: TextStyle(
                        color: Colors.white,
                        fontSize: 32,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                    SizedBox(height: 5),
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
      ),
    );
  }
}
```

### 3. Uso en tu App

```dart
// En cualquier pantalla
SOSButton(
  userName: 'Ana Torres',
  userCedula: '1234567890',
)
```

---

## 📋 Campos Enviados

### Requeridos (del usuario)

| Campo | Tipo | Descripción | Ejemplo |
|-------|------|-------------|---------|
| `location.lat` | Number | Latitud GPS | `-0.1807` |
| `location.lng` | Number | Longitud GPS | `-78.4678` |
| `reportedBy` | String | Nombre del usuario | `"Ana Torres"` |
| `userCedula` | String | Cédula/DNI del usuario | `"1234567890"` |
| `reportedAt` | Timestamp | Fecha/hora del SOS | Firebase Timestamp |

### Automáticos (agregados por el código)

| Campo | Valor Fijo |
|-------|-----------|
| `type` | `"other"` |
| `priority` | `"high"` |
| `status` | `"pending"` |
| `description` | `"Botón SOS activado"` |

---

## 🔥 Ejemplo de Documento en Firestore

Cuando presiones el botón SOS, se creará esto en Firestore:

```json
{
  "location": {
    "lat": -0.1807,
    "lng": -78.4678
  },
  "reportedBy": "Ana Torres",
  "userCedula": "1234567890",
  "reportedAt": "2024-01-15T10:30:00.000Z",
  "type": "other",
  "priority": "high",
  "status": "pending",
  "description": "Botón SOS activado"
}
```

---

## 🎯 Flujo Completo

```
1. Usuario mantiene presionado botón SOS
   ↓
2. Aparece confirmación "¿Necesitas ayuda?"
   ↓
3. Usuario confirma "SÍ, ENVIAR SOS"
   ↓
4. App obtiene ubicación GPS
   ↓
5. App crea documento en Firestore
   ↓
6. Dashboard web detecta alerta en < 1 segundo
   ↓
7. Marcador ⚠️ rojo aparece en el mapa
   ↓
8. Alerta aparece en panel con nombre y cédula
   ↓
9. Operador asigna unidad policial
   ↓
10. Ayuda va en camino
```

---

## 🧪 Test Rápido

### Desde Firebase Console

1. Ve a Firestore Database
2. Colección: `incidents`
3. Agregar documento
4. Copia y pega:

```json
{
  "location": {
    "lat": -0.1807,
    "lng": -78.4678
  },
  "reportedBy": "TEST USER",
  "userCedula": "0000000000",
  "reportedAt": "2024-01-15T10:30:00Z",
  "type": "other",
  "priority": "high",
  "status": "pending",
  "description": "Botón SOS activado"
}
```

5. Verifica que aparezca en el dashboard web

---

## 🔐 Permisos Necesarios

### Android (`AndroidManifest.xml`)

```xml
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
<uses-permission android:name="android.permission.ACCESS_COARSE_LOCATION" />
```

### iOS (`Info.plist`)

```xml
<key>NSLocationWhenInUseUsageDescription</key>
<string>Necesitamos tu ubicación para enviar alertas de emergencia</string>
```

---

## 🚨 Importante

1. ✅ **Siempre pide confirmación** antes de enviar SOS
2. ✅ **No envíes ubicación en segundo plano** - solo al presionar botón
3. ✅ **Valida que el usuario tenga internet** antes de enviar
4. ✅ **Muestra loading** mientras se envía
5. ✅ **Confirma al usuario** cuando se envió exitosamente

---

## 📞 Soporte

Si tienes problemas:
- Verifica que Firebase esté configurado correctamente
- Chequea permisos de ubicación
- Revisa la consola de Flutter para errores
- Verifica que Firestore permita escritura (reglas de seguridad)

---

## ✨ Próximos Pasos (Opcional)

Si quieres mejorar la app después:
- [ ] Agregar foto/video
- [ ] Chat con operador
- [ ] Ver estado de ayuda en camino
- [ ] Historial de SOS enviados
- [ ] Contactos de emergencia
