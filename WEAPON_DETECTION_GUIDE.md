# Guía de Implementación - Detección de Armas

## 📋 Resumen de Requerimientos

Basado en tus necesidades:
- ✅ Detectar: Pistolas, rifles y armas blancas
- ✅ Modo: Solo armas (desactivar detección de personas)
- ✅ Performance: Balanceado 10-15 FPS
- ✅ Estrategia: Modelo pre-entrenado inicial → Entrenar modelo personalizado después

---

## 🎯 Opciones de Modelos Pre-entrenados

### Opción 1: Roboflow Universe (RECOMENDADO para empezar) ⭐

**Ventajas**:
- ✅ Modelos ya entrenados y listos para TFLite
- ✅ Gran variedad de datasets de armas
- ✅ Exportación directa a TFLite
- ✅ Gratis para uso personal

**Modelos disponibles**:

1. **Weapon Detection v1** - General
   - Clases: `gun`, `knife`, `rifle`
   - Precisión: ~85%
   - Dataset: ~15,000 imágenes
   - Link: https://universe.roboflow.com/weapon-detection/weapon-detection-vhvws

2. **Gun Detection** - Específico para armas de fuego
   - Clases: `handgun`, `rifle`, `shotgun`
   - Precisión: ~90%
   - Dataset: ~20,000 imágenes
   - Link: https://universe.roboflow.com/gun-detection

3. **Knife Detection**
   - Clases: `knife`, `blade`, `machete`
   - Precisión: ~80%
   - Dataset: ~8,000 imágenes

**Cómo obtener el modelo**:

```bash
1. Ve a Roboflow Universe
2. Busca "weapon detection"
3. Selecciona un dataset que te guste
4. Click en "Download Dataset"
5. Formato: "TensorFlow Lite (TFLITE)"
6. Version: Latest trained version
7. Descarga el archivo .tflite
```

### Opción 2: TensorFlow Hub

**Modelos adaptables**:
- SSD MobileNet V2 (ligero, rápido)
- EfficientDet Lite (mejor precisión)

**Proceso**:
1. Descargar modelo base de TensorFlow Hub
2. Fine-tuning con dataset de armas
3. Convertir a TFLite
4. Optimizar para móvil

**Link**: https://tfhub.dev/s?deployment-format=lite&q=object%20detection

### Opción 3: Teachable Machine (Más fácil pero menos preciso)

**Para prototipos rápidos**:
1. Ve a https://teachablemachine.withgoogle.com/
2. Sube imágenes de armas
3. Entrena en el navegador
4. Exporta a TFLite

**NO RECOMENDADO para producción** - Solo para testing inicial

---

## 🚀 Plan de Implementación - Fase por Fase

### FASE 1: Integración de Modelo Pre-entrenado (1-2 horas)

#### Paso 1.1: Obtener el Modelo

**Opción A - Roboflow (RECOMENDADO)**:

```bash
# Pasos:
1. Ir a: https://universe.roboflow.com/weapon-detection/weapon-detection-vhvws
2. Click "Download Dataset"
3. Seleccionar formato: "TensorFlow Lite"
4. Descargar archivo: weapon_detection.tflite
```

**Opción B - Usar modelo que yo proporciono** (temporal para testing):

Si no encuentras un buen modelo, puedo ayudarte a:
- Convertir un modelo YOLO a TFLite
- Buscar un modelo específico
- Configurar uno desde TensorFlow Hub

#### Paso 1.2: Agregar Modelo al Proyecto

```bash
# Ubicación del archivo
app/src/main/assets/weapon_detection.tflite

# O renombrar para consistencia
app/src/main/assets/mobilenet_weapons.tflite
```

#### Paso 1.3: Actualizar ObjectDetectorHelper

**Agregar constante para nuevo modelo**:

```kotlin
// ObjectDetectorHelper.kt - línea 120
companion object {
    const val DELEGATE_CPU = 0
    const val DELEGATE_NNAPI = 2
    const val MODEL_MOBILENETV1 = 0
    const val MODEL_EFFICIENTDETV0 = 1
    const val MODEL_WEAPON_DETECTION = 2  // ← NUEVO
}
```

**Actualizar selección de modelo**:

```kotlin
// ObjectDetectorHelper.kt - línea 63
val modelName = when (currentModel) {
    MODEL_MOBILENETV1 -> "mobilenetv1.tflite"
    MODEL_EFFICIENTDETV0 -> "efficientdet-lite0.tflite"
    MODEL_WEAPON_DETECTION -> "weapon_detection.tflite"  // ← NUEVO
    else -> "mobilenetv1.tflite"
}
```

**Cambiar las clases permitidas**:

```kotlin
// ObjectDetectorHelper.kt - línea 46
// ANTES (personas):
.setLabelAllowList(listOf("person"))

// DESPUÉS (armas):
.setLabelAllowList(listOf("gun", "knife", "rifle", "handgun", "weapon"))
```

#### Paso 1.4: Actualizar DetectionFragment

```kotlin
// DetectionFragment.kt - línea 67
objectDetectorHelper = ObjectDetectorHelper(
    context = requireContext(),
    objectDetectorListener = this,
    currentModel = ObjectDetectorHelper.MODEL_WEAPON_DETECTION  // ← CAMBIO
)
```

#### Paso 1.5: Actualizar AlertConfig

```kotlin
// DetectionFragment.kt - línea 63
// ANTES:
private val alertConfig = AlertConfig.personDetection()

// DESPUÉS:
private val alertConfig = AlertConfig.weaponDetection()
```

**Eso es todo!** Con estos cambios, la app detectará armas en lugar de personas.

---

### FASE 2: Ajustar Configuración de Alertas (30 min)

#### Configuración Recomendada para Armas

```kotlin
// models/AlertConfig.kt
fun weaponDetection() = AlertConfig(
    detectedObject = "weapon",
    framesThreshold = 5,         // ← MENOS frames (armas son más críticas)
    minConfidence = 0.75f,       // ← MÁS confianza (evitar falsos positivos)
    cooldownPeriodMs = 60_000,   // ← 1 minuto (armas son serias)
    incidentType = IncidentType.ROBBERY,
    priority = Priority.HIGH,
    description = "Arma detectada"
)
```

**¿Por qué estos valores?**

| Parámetro | Personas | Armas | Razón |
|-----------|----------|-------|-------|
| Frames | 15 | 5 | Armas requieren respuesta inmediata |
| Confianza | 0.6 | 0.75 | Evitar falsos positivos críticos |
| Cooldown | 30s | 60s | Dar tiempo para responder |
| Prioridad | MEDIUM | HIGH | Armas son emergencias |

---

### FASE 3: Testing y Ajustes (1-2 horas)

#### 3.1 Preparar Dataset de Prueba

Necesitas imágenes/videos con armas para probar:

**Opción A - Usar imágenes de internet**:
```bash
# Descargar imágenes de prueba
1. Buscar en Google Images: "gun detection test images"
2. Descargar 10-20 imágenes con armas
3. Probar apuntando cámara a la pantalla con las imágenes
```

**Opción B - Videos de prueba**:
```bash
# YouTube videos públicos de entrenamiento policial
# Películas/series (con armas visibles)
# IMPORTANTE: Solo para testing, no distribuir
```

#### 3.2 Métricas a Medir

Durante testing, documenta:

```markdown
## Test Results

### Precisión
- True Positives (detectó arma real): __/20
- False Positives (detectó arma que no existe): __/20
- False Negatives (no detectó arma real): __/20

### Performance
- FPS promedio: __ fps
- Latencia de detección: __ ms
- Frames necesarios para alerta: __

### Condiciones
- Iluminación: Buena / Media / Baja
- Distancia: Cerca (<2m) / Media (2-5m) / Lejos (>5m)
- Ángulo: Frontal / Lateral / Inclinado
```

#### 3.3 Ajustar Umbrales

Basado en resultados:

```kotlin
// Si hay muchos FALSE POSITIVES:
minConfidence = 0.80f  // Aumentar confianza
framesThreshold = 8    // Requerir más frames

// Si hay muchos FALSE NEGATIVES:
minConfidence = 0.65f  // Reducir confianza
framesThreshold = 3    // Requerir menos frames
```

---

### FASE 4: Detección Múltiple - Personas + Armas (Opcional)

Si eventualmente quieres detectar ambos:

#### Opción A: Dos Modelos Separados (Más preciso)

```kotlin
// DetectionFragment.kt
private lateinit var personDetector: ObjectDetectorHelper
private lateinit var weaponDetector: ObjectDetectorHelper

// Alternar en cada frame
private var frameCount = 0
override fun onResults(...) {
    frameCount++
    if (frameCount % 2 == 0) {
        // Frame par: detectar personas
        personAlertManager.processDetections(results)
    } else {
        // Frame impar: detectar armas
        weaponAlertManager.processDetections(results)
    }
}
```

#### Opción B: Modelo Combinado (Más eficiente)

Entrenar un solo modelo que detecte: `person`, `gun`, `knife`, `rifle`

---

### FASE 5: Entrenar Modelo Personalizado (Futuro)

Cuando quieras mejorar la precisión con tus propios datos:

#### 5.1 Recolectar Dataset

**Herramientas**:
- **Roboflow**: Anotar imágenes online
- **LabelImg**: Software desktop para anotar
- **CVAT**: Plataforma open source

**Cantidad mínima**:
- **Mínimo**: 500 imágenes por clase
- **Recomendado**: 2,000+ imágenes por clase
- **Ideal**: 5,000+ imágenes por clase

**Distribución**:
```
Dataset/
├── train/ (70%)
│   ├── gun/ (1,400 imágenes)
│   ├── knife/ (1,400 imágenes)
│   └── rifle/ (1,400 imágenes)
├── validation/ (20%)
│   ├── gun/ (400 imágenes)
│   ├── knife/ (400 imágenes)
│   └── rifle/ (400 imágenes)
└── test/ (10%)
    ├── gun/ (200 imágenes)
    ├── knife/ (200 imágenes)
    └── rifle/ (200 imágenes)
```

#### 5.2 Entrenar Modelo

**Opción A - Roboflow (Más fácil)**:

```bash
1. Crear cuenta en Roboflow.com
2. Subir dataset
3. Anotar imágenes (si no están anotadas)
4. Generar dataset (Preprocessing + Augmentation)
5. Entrenar modelo (1-2 horas)
6. Exportar a TFLite
```

**Opción B - Google Colab (Gratis, más control)**:

```python
# Notebook para entrenar desde cero
# Ver: WEAPON_TRAINING_NOTEBOOK.md (crear después)
```

**Opción C - Teachable Machine (Rápido pero limitado)**:

```bash
1. https://teachablemachine.withgoogle.com/
2. Subir imágenes por clase
3. Entrenar en navegador
4. Exportar TFLite
```

#### 5.3 Optimizar Modelo

```python
# Convertir a TFLite con optimización
converter = tf.lite.TFLiteConverter.from_saved_model(model_path)
converter.optimizations = [tf.lite.Optimize.DEFAULT]
converter.target_spec.supported_types = [tf.float16]  # Reduce tamaño 50%
tflite_model = converter.convert()
```

---

## 🛠️ Arquitecturas Alternativas

### Arquitectura 1: Modelo Único Multi-clase (RECOMENDADO)

```kotlin
// Un solo modelo detecta todo
.setLabelAllowList(listOf("person", "gun", "knife", "rifle"))

// Diferentes configs por tipo
when (detectedObject) {
    "gun", "rifle", "knife" -> weaponConfig
    "person" -> personConfig
}
```

**Ventajas**:
- ✅ Más eficiente (un solo modelo)
- ✅ Detecta interacciones (persona + arma)
- ✅ Mejor performance

### Arquitectura 2: Cascada (Persona → Arma)

```kotlin
// Paso 1: Detectar persona
if (personDetected) {
    // Paso 2: Solo entonces buscar arma
    runWeaponDetection()
}
```

**Ventajas**:
- ✅ Ahorra recursos
- ✅ Reduce falsos positivos (armas en TV, juguetes)
- ✅ Contextual

### Arquitectura 3: Modelos Paralelos

```kotlin
// Dos modelos simultáneos
personResults = personModel.detect(frame)
weaponResults = weaponModel.detect(frame)

// Procesar ambos
if (weaponResults.isNotEmpty()) {
    triggerHighPriorityAlert()
}
```

**Ventajas**:
- ✅ Máxima cobertura
- ❌ Consume más recursos

---

## 📊 Comparación de Modelos TFLite

| Modelo | Tamaño | Velocidad | Precisión | Uso |
|--------|--------|-----------|-----------|-----|
| SSD MobileNet V1 | 4 MB | ~30ms | 75% | Rápido, móviles antiguos |
| SSD MobileNet V2 | 7 MB | ~40ms | 82% | Balance precio/calidad |
| EfficientDet-Lite0 | 5 MB | ~45ms | 85% | Mejor precisión ligero |
| EfficientDet-Lite2 | 11 MB | ~80ms | 90% | Alta precisión |
| YOLOv5n (TFLite) | 4 MB | ~35ms | 80% | YOLO optimizado |
| YOLOv8n (TFLite) | 6 MB | ~40ms | 85% | YOLO más reciente |

**Recomendación**: Empezar con **SSD MobileNet V2** o **EfficientDet-Lite0**

---

## 🔧 Código Completo de Integración

### 1. Actualizar ObjectDetectorHelper.kt

```kotlin
// Agregar en línea 46
.setLabelAllowList(listOf("gun", "knife", "rifle", "weapon", "handgun"))

// Agregar en línea 63
MODEL_WEAPON_DETECTION -> "weapon_detection.tflite"

// Agregar en companion object (línea 120)
const val MODEL_WEAPON_DETECTION = 2
```

### 2. Actualizar DetectionFragment.kt

```kotlin
// Línea 67 - Inicializar con modelo de armas
objectDetectorHelper = ObjectDetectorHelper(
    context = requireContext(),
    objectDetectorListener = this,
    currentModel = ObjectDetectorHelper.MODEL_WEAPON_DETECTION
)

// Línea 63 - Usar config de armas
private val alertConfig = AlertConfig.weaponDetection()
```

### 3. Verificar AlertConfig.kt ya tiene weaponDetection()

```kotlin
// Ya está creado en models/AlertConfig.kt
fun weaponDetection() = AlertConfig(
    detectedObject = "weapon",
    framesThreshold = 5,
    minConfidence = 0.7f,
    cooldownPeriodMs = 60_000,
    incidentType = IncidentType.ROBBERY,
    priority = Priority.HIGH,
    description = "Arma detectada"
)
```

---

## 🎨 Actualizar UI para Armas

### fragment_detection.xml

Opcional: Cambiar colores para armas:

```xml
<!-- Cambiar color de alerta a rojo más intenso -->
<ProgressBar
    android:progressTint="@android:color/holo_red_dark"  <!-- Más crítico -->
```

### DetectionFragment.kt

```kotlin
// Personalizar mensaje de alerta
private fun showAlertSentNotification(detectionResult: DetectionResult) {
    binding.detectionStatusText.text = "⚠️ ARMA DETECTADA!"
    binding.alertInfoText.text = "ALERTA CRÍTICA enviada al operador\n" +
        "Tipo: ${detectionResult.detectedObject}\n" +
        "Confianza: ${String.format("%.1f%%", detectionResult.confidence * 100)}"

    // Vibración de emergencia
    val vibrator = requireContext().getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 200, 100, 200), -1))
}
```

---

## 📚 Recursos y Fuentes de Modelos

### Modelos Pre-entrenados

1. **Roboflow Universe**
   - https://universe.roboflow.com/search?q=weapon
   - Filtrar por: "TensorFlow Lite" compatible

2. **TensorFlow Hub**
   - https://tfhub.dev/
   - Buscar: "object detection lite"

3. **GitHub Repositories**
   - YOLOv5-TFLite: https://github.com/ultralytics/yolov5
   - TFLite Model Maker: https://www.tensorflow.org/lite/models/modify/model_maker

### Datasets para Entrenar

1. **Open Images Dataset V7**
   - Clase "Gun", "Knife", "Rifle"
   - https://storage.googleapis.com/openimages/web/index.html

2. **COCO Dataset**
   - Algunas clases de armas
   - https://cocodataset.org/

3. **Kaggle Datasets**
   - "Weapon Detection Dataset"
   - "Gun Detection Images"
   - https://www.kaggle.com/search?q=weapon+detection

### Herramientas de Anotación

1. **Roboflow** (Online, fácil)
   - https://roboflow.com/

2. **LabelImg** (Desktop, gratis)
   - https://github.com/heartexlabs/labelImg

3. **CVAT** (Online, open source)
   - https://cvat.org/

---

## ⚠️ Consideraciones Legales y Éticas

### Antes de Desplegar

1. **Privacidad**
   - ✅ Informar a usuarios que están siendo monitoreados
   - ✅ No guardar imágenes sin consentimiento
   - ✅ Cumplir con GDPR/leyes locales de privacidad

2. **Falsos Positivos**
   - ⚠️ Objetos similares (juguetes, herramientas)
   - ⚠️ Armas en pantallas (TV, monitores)
   - ⚠️ Gestos con las manos

3. **Responsabilidad**
   - ⚠️ El sistema es asistencia, no reemplazo de vigilancia humana
   - ⚠️ Siempre verificar alertas antes de actuar
   - ⚠️ Documentar tasa de falsos positivos/negativos

4. **Testing Extensivo**
   - ✅ Probar en múltiples condiciones de luz
   - ✅ Diferentes ángulos y distancias
   - ✅ Varios tipos de armas
   - ✅ Escenarios con personas y sin personas

---

## 🚦 Checklist de Implementación

### Fase 1: Setup Básico
- [ ] Descargar modelo TFLite de armas
- [ ] Colocar en `app/src/main/assets/`
- [ ] Actualizar `ObjectDetectorHelper.kt` (constante + nombre)
- [ ] Actualizar `DetectionFragment.kt` (usar nuevo modelo)
- [ ] Cambiar `alertConfig` a `weaponDetection()`
- [ ] Compilar y verificar que no hay errores

### Fase 2: Testing Inicial
- [ ] Probar con imágenes de armas
- [ ] Medir FPS y latencia
- [ ] Documentar falsos positivos
- [ ] Ajustar `minConfidence`
- [ ] Ajustar `framesThreshold`

### Fase 3: Optimización
- [ ] Probar diferentes modelos (MobileNet vs EfficientDet)
- [ ] Optimizar umbrales para tu caso de uso
- [ ] Implementar vibración en alerta
- [ ] Personalizar UI para armas
- [ ] Testing en condiciones reales

### Fase 4: Dashboard
- [ ] Verificar alertas llegan a Firebase
- [ ] Confirmar `type: "robbery"` y `priority: "high"`
- [ ] Verificar visualización en dashboard
- [ ] Ajustar colores/iconos para armas

### Fase 5: Producción (Futuro)
- [ ] Recolectar dataset propio
- [ ] Entrenar modelo personalizado
- [ ] A/B testing con modelo actual
- [ ] Monitorear métricas en producción
- [ ] Iterar basado en feedback

---

## 🎯 Próximos Pasos Inmediatos

### Paso 1: Conseguir Modelo (HOY)

**Opción Rápida - Roboflow**:
```bash
1. Ir a: https://universe.roboflow.com/weapon-detection/weapon-detection-vhvws
2. Crear cuenta gratis
3. Click "Download Dataset"
4. Formato: TensorFlow Lite
5. Descargar
6. Renombrar a: weapon_detection.tflite
7. Mover a: app/src/main/assets/
```

**Opción Alternativa - Modelo que puedo ayudarte a conseguir**:
Si tienes problemas, puedo:
- Buscar un modelo específico
- Convertir YOLO a TFLite
- Ayudarte a entrenar uno básico

### Paso 2: Integrar (1 HORA)

Seguir los cambios de código arriba:
1. Actualizar ObjectDetectorHelper
2. Actualizar DetectionFragment
3. Compilar
4. Probar

### Paso 3: Testing (2 HORAS)

1. Buscar imágenes de prueba
2. Probar detección
3. Ajustar umbrales
4. Documentar resultados

---

## 📝 Plantilla de Documentación de Testing

```markdown
# Weapon Detection Testing Report

## Modelo Usado
- Nombre: [nombre del modelo]
- Fuente: [Roboflow / TensorFlow Hub / Custom]
- Clases: [gun, knife, rifle]
- Tamaño: [X MB]

## Configuración
- Frames Threshold: 5
- Min Confidence: 0.75
- Cooldown: 60s

## Resultados

### Test 1: Pistolas
- Imágenes probadas: 20
- True Positives: 17/20 (85%)
- False Positives: 2/20 (10%)
- False Negatives: 3/20 (15%)
- FPS promedio: 12 fps

### Test 2: Cuchillos
- Imágenes probadas: 15
- True Positives: 10/15 (66%)
- False Positives: 3/15 (20%)
- False Negatives: 5/15 (33%)
- FPS promedio: 13 fps

### Test 3: Rifles
- Imágenes probadas: 10
- True Positives: 9/10 (90%)
- False Positives: 0/10 (0%)
- False Negatives: 1/10 (10%)
- FPS promedio: 11 fps

## Observaciones
- [Funciona mejor con pistolas que con cuchillos]
- [Distancia óptima: 2-4 metros]
- [Requiere buena iluminación]

## Ajustes Recomendados
- [ ] Aumentar confianza para cuchillos: 0.80
- [ ] Reducir frames threshold para rifles: 3
- [ ] Agregar más datos de entrenamiento para cuchillos
```

---

## 💡 Consejos Finales

1. **Empieza Simple**
   - Usa modelo pre-entrenado primero
   - No optimices prematuramente
   - Prueba en condiciones reales rápido

2. **Mide Todo**
   - FPS
   - Precisión
   - Latencia
   - Batería consumida

3. **Itera Rápido**
   - Prueba → Mide → Ajusta → Repite
   - Fallos rápidos son OK
   - Aprende de falsos positivos

4. **Planifica Largo Plazo**
   - Modelo pre-entrenado: Fase 1 (1 semana)
   - Dataset propio: Fase 2 (1 mes)
   - Modelo custom: Fase 3 (2 meses)
   - Optimización: Fase 4 (continuo)

---

**¿Listo para empezar?**

Te recomiendo:
1. Descargar modelo de Roboflow (link arriba)
2. Hacer los 3 cambios de código
3. Probar con imágenes de Google
4. Documentar resultados
5. Preguntarme si necesitas ayuda

---

**Última actualización**: 28 de Enero, 2025
**Versión**: 1.0
**Estado**: Guía completa lista para implementación
