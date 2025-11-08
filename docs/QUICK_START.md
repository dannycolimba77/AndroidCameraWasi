# 🚀 Quick Start - Botón SOS en 5 Minutos

## Lo Mínimo que Necesitas

### 📱 En tu App Flutter:

```dart
await FirebaseFirestore.instance.collection('incidents').add({
  'location': {
    'lat': position.latitude,
    'lng': position.longitude,
  },
  'reportedBy': 'Ana Torres',
  'userCedula': '1234567890',
  'reportedAt': FieldValue.serverTimestamp(),
  'type': 'other',
  'priority': 'high',
  'status': 'pending',
  'description': 'Botón SOS activado',
});
```

### ✅ Eso es todo!

El dashboard web automáticamente:
- ✅ Detectará la alerta en tiempo real
- ✅ Mostrará un marcador ⚠️ en el mapa
- ✅ Agregará la alerta a la lista de pendientes
- ✅ Permitirá al operador asignar una unidad
- ✅ Mostrará la ruta en tiempo real

---

## 📊 Campos Enviados

| Campo | Valor | Descripción |
|-------|-------|-------------|
| `location.lat` | `-0.1807` | GPS del usuario |
| `location.lng` | `-78.4678` | GPS del usuario |
| `reportedBy` | `"Ana Torres"` | Nombre del usuario |
| `userCedula` | `"1234567890"` | Cédula del usuario |
| `reportedAt` | Timestamp | Hora actual |
| `type` | `"other"` | Tipo de alerta |
| `priority` | `"high"` | Siempre alta |
| `status` | `"pending"` | Estado inicial |
| `description` | `"Botón SOS activado"` | Descripción |

---

## 🎯 Código Completo del Botón

```dart
import 'package:flutter/material.dart';
import 'package:cloud_firestore/cloud_firestore.dart';
import 'package:geolocator/geolocator.dart';

ElevatedButton(
  onPressed: () async {
    // 1. Obtener ubicación
    Position position = await Geolocator.getCurrentPosition();

    // 2. Enviar a Firestore
    await FirebaseFirestore.instance.collection('incidents').add({
      'location': {
        'lat': position.latitude,
        'lng': position.longitude,
      },
      'reportedBy': 'TU_NOMBRE_AQUI',
      'userCedula': 'TU_CEDULA_AQUI',
      'reportedAt': FieldValue.serverTimestamp(),
      'type': 'other',
      'priority': 'high',
      'status': 'pending',
      'description': 'Botón SOS activado',
    });

    // 3. Mostrar confirmación
    print('✅ SOS enviado');
  },
  child: Text('SOS'),
)
```

---

## 📖 Guías Completas

- **Guía Simple**: [SIMPLE_SOS_GUIDE.md](SIMPLE_SOS_GUIDE.md)
- **Guía Completa**: [APP_INTEGRATION_GUIDE.md](APP_INTEGRATION_GUIDE.md)
- **Documentación**: [README.md](README.md)
