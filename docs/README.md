# 📚 Documentación WasiOperator

Documentación completa del sistema WasiOperator - Plataforma de gestión de seguridad vecinal y policial.

---

## 📂 Estructura de Documentación

### 1. **Guía Simple - Botón SOS** ⭐ RECOMENDADO
- **Archivo**: `SIMPLE_SOS_GUIDE.md`
- **Descripción**: Integración ultra simple - solo botón SOS que envía ubicación + datos del usuario
- **Incluye**:
  - Solo 5 campos requeridos
  - Código Flutter completo en menos de 100 líneas
  - Sin complicaciones - directo al grano
  - **Perfecto para empezar**

### 2. **Guía de Integración Completa**
- **Archivo**: `APP_INTEGRATION_GUIDE.md`
- **Descripción**: Guía completa con todas las funcionalidades avanzadas
- **Incluye**:
  - Múltiples tipos de alertas
  - Modelos de datos completos
  - Servicio de alertas avanzado
  - Ejemplos de UI complejos
  - Reglas de seguridad
  - Flujo completo del sistema

### 3. **Ejemplos de Código**
- **Carpeta**: `examples/`
- **Archivos**:
  - `flutter_example.dart` - Código completo listo para copiar y pegar
  - `sample_incident.json` - Ejemplo de estructura de datos

---

## 🚀 Inicio Rápido

### Para Desarrolladores Flutter

#### Opción 1: Simple SOS (Recomendado para empezar) ⭐

1. **Lee la guía simple**:
   ```bash
   cat docs/SIMPLE_SOS_GUIDE.md
   ```

2. **Instala solo 3 dependencias**:
   ```yaml
   dependencies:
     firebase_core: ^2.24.2
     cloud_firestore: ^4.13.6
     geolocator: ^10.1.0
   ```

3. **Copia el código del botón SOS** (está en la guía)

4. **Envía tu primera alerta**:
   - Solo necesitas: ubicación + nombre + cédula
   - Todo lo demás es automático

#### Opción 2: Integración Completa (Para más funcionalidades)

1. **Lee la guía completa**:
   ```bash
   cat docs/APP_INTEGRATION_GUIDE.md
   ```

2. **Copia el código de ejemplo**:
   ```bash
   cp docs/examples/flutter_example.dart lib/services/
   ```

3. **Instala dependencias completas**:
   ```yaml
   dependencies:
     firebase_core: ^2.24.2
     cloud_firestore: ^4.13.6
     geolocator: ^10.1.0
     geocoding: ^2.1.1
   ```

### Para Testing Rápido

1. **Ir a Firebase Console**:
   - https://console.firebase.google.com
   - Selecciona tu proyecto "wasioperator"

2. **Crear un documento de prueba**:
   - Ve a Firestore Database
   - Colección: `incidents`
   - Copia el contenido de `examples/sample_incident.json`
   - Pega y guarda

3. **Verifica en el dashboard**:
   - Abre http://localhost:3000/dashboard
   - Deberías ver la alerta aparecer inmediatamente

---

## 📊 Estructura de Datos

### Colecciones de Firestore

#### 1. **incidents** (Alertas/Incidentes)
```typescript
{
  id: string (auto),
  type: "robbery" | "medical" | "fire" | "domestic" | "vandalism" | "suspicious" | "other",
  priority: "high" | "medium" | "low",
  status: "pending" | "assigned" | "in_progress" | "resolved" | "dismissed",
  description: string,
  location: {
    lat: number,
    lng: number,
    address?: string
  },
  reportedBy: string,
  reportedAt: Timestamp,
  assignedUnitId?: string,
  resolvedAt?: Timestamp,
  notes?: string,
  images?: string[]
}
```

#### 2. **units** (Unidades Policiales)
```typescript
{
  id: string,
  code: string,              // "P-101"
  status: "available" | "busy" | "en_route" | "off_duty",
  location: {
    lat: number,
    lng: number,
    address?: string
  },
  officerName: string,
  officerRank: string,
  assignedIncidentId?: string,
  equipment?: string[],
  lastUpdate: Timestamp
}
```

---

## 🔄 Flujo de Trabajo

```
1. Usuario en App Flutter presiona botón de emergencia
   ↓
2. App obtiene ubicación GPS del dispositivo
   ↓
3. App envía alerta a Firestore (colección 'incidents')
   ↓
4. Dashboard Web detecta cambio en tiempo real
   ↓
5. Marcador aparece en el mapa
   ↓
6. Alerta aparece en panel de alertas
   ↓
7. Operador asigna unidad policial
   ↓
8. Unidad inicia ruta hacia el incidente
   ↓
9. Línea azul muestra ruta en tiempo real
   ↓
10. Unidad llega → Alerta desaparece del mapa
```

---

## 🎨 Tipos de Incidentes

| Tipo | Código | Emoji | Color | Prioridad Sugerida |
|------|--------|-------|-------|-------------------|
| Robo | `robbery` | 🔫 | Rojo | high |
| Médico | `medical` | 🏥 | Azul | high |
| Incendio | `fire` | 🔥 | Naranja | high |
| Violencia Doméstica | `domestic` | ⚠️ | Amarillo | high |
| Vandalismo | `vandalism` | 🔨 | Morado | medium |
| Sospechoso | `suspicious` | 👁️ | Gris | medium |
| Otro | `other` | ⚠️ | Gris | low/medium |

---

## 🔐 Seguridad

### Reglas de Firestore

```javascript
// Usuarios pueden crear alertas
allow create: if request.auth != null;

// Solo operadores pueden leer/actualizar
allow read, update: if request.auth.token.role == 'operator';

// No se permite eliminar
allow delete: if false;
```

### Autenticación Requerida

- **App Flutter**: Firebase Authentication (Email/Password, Google, etc.)
- **Dashboard Web**: Firebase Authentication con rol "operator"

---

## 🧪 Testing

### Test Manual desde Flutter

```dart
// Ejecuta esto para probar
void testAlert() async {
  final service = WasiOperatorAlertService();

  await service.sendEmergencyAlert(
    type: IncidentType.robbery,
    priority: Priority.high,
    description: 'TEST: Alerta de prueba',
    userId: 'test_user',
  );
}
```

### Test desde Firestore Console

1. Ve a Firestore
2. Crea documento en `incidents`
3. Usa el JSON de `examples/sample_incident.json`
4. Verifica en dashboard web

### Verificación Exitosa

- ✅ Marcador aparece en mapa con emoji correcto
- ✅ Color según prioridad (rojo=high, amarillo=medium, azul=low)
- ✅ Animación de pulso si es prioridad alta
- ✅ Aparece en lista de alertas del panel derecho
- ✅ Coordenadas correctas en Quito, Ecuador

---

## 🐛 Troubleshooting

### Problema: Alerta no aparece en el mapa

**Soluciones**:
1. Verifica que el documento se creó en Firestore
2. Chequea que el status sea "pending"
3. Confirma que las coordenadas estén en formato numérico (no string)
4. Verifica que el navegador tenga conexión a Firebase

### Problema: Error de permisos de ubicación

**Soluciones**:
1. En Android: Agrega permisos en `AndroidManifest.xml`
2. En iOS: Agrega claves en `Info.plist`
3. Solicita permisos antes de enviar alerta

### Problema: Ruta no se muestra

**Soluciones**:
1. Verifica que Google Maps API Key tenga habilitado Directions API
2. Chequea que la librería `geometry` esté incluida
3. Revisa la consola del navegador para errores

---

## 📞 Soporte

**Recursos**:
- Firebase Docs: https://firebase.google.com/docs
- Flutter Geolocator: https://pub.dev/packages/geolocator
- Google Maps API: https://developers.google.com/maps

**Contacto**:
- Email: soporte@wasioperator.com
- GitHub Issues: [Reportar problema]

---

## 🗺️ Roadmap

### Versión 1.0 (Actual)
- ✅ Dashboard web con mapa en tiempo real
- ✅ Alertas desde app móvil
- ✅ Asignación automática de unidades
- ✅ Rutas tipo Uber con animación
- ✅ Bottom sheets para UI limpia

### Versión 1.1 (Próximamente)
- [ ] Chat en tiempo real operador-usuario
- [ ] Notificaciones push
- [ ] Tracking de estado de unidad asignada
- [ ] Historial de alertas

### Versión 2.0 (Futuro)
- [ ] Subida de imágenes/videos
- [ ] Mapa de calor (heatmap)
- [ ] Predicción de zonas de riesgo
- [ ] Dashboard móvil para patrullas

---

## 📄 Licencia

Este proyecto es propiedad de WasiOperator.
Para uso comercial, contactar a: contacto@wasioperator.com
