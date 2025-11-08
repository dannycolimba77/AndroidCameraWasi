# ⚡ Setup Rápido - Cambio a Detección de Armas

## TL;DR - 3 Cambios en 5 Minutos

### 1️⃣ Obtener Modelo

**Descargar modelo pre-entrenado**:
```
https://universe.roboflow.com/weapon-detection/weapon-detection-vhvws
→ Download Dataset
→ Format: TensorFlow Lite
→ Descargar weapon_detection.tflite
→ Colocar en: app/src/main/assets/weapon_detection.tflite
```

### 2️⃣ Tres Cambios de Código

#### Cambio 1: `ObjectDetectorHelper.kt`

```kotlin
// Línea 46 - Cambiar clases permitidas
// ANTES:
.setLabelAllowList(listOf("person"))

// DESPUÉS:
.setLabelAllowList(listOf("gun", "knife", "rifle", "weapon", "handgun"))
```

```kotlin
// Línea 63 - Agregar nuevo modelo
val modelName = when (currentModel) {
    MODEL_MOBILENETV1 -> "mobilenetv1.tflite"
    MODEL_EFFICIENTDETV0 -> "efficientdet-lite0.tflite"
    MODEL_WEAPON_DETECTION -> "weapon_detection.tflite"  // ← AGREGAR
    else -> "mobilenetv1.tflite"
}
```

```kotlin
// Línea 120 - Agregar constante
companion object {
    const val DELEGATE_CPU = 0
    const val DELEGATE_NNAPI = 2
    const val MODEL_MOBILENETV1 = 0
    const val MODEL_EFFICIENTDETV0 = 1
    const val MODEL_WEAPON_DETECTION = 2  // ← AGREGAR
}
```

#### Cambio 2: `DetectionFragment.kt`

```kotlin
// Línea 67 - Usar modelo de armas
objectDetectorHelper = ObjectDetectorHelper(
    context = requireContext(),
    objectDetectorListener = this,
    currentModel = ObjectDetectorHelper.MODEL_WEAPON_DETECTION  // ← CAMBIAR
)
```

#### Cambio 3: `DetectionFragment.kt`

```kotlin
// Línea 63 - Usar configuración de armas
// ANTES:
private val alertConfig = AlertConfig.personDetection()

// DESPUÉS:
private val alertConfig = AlertConfig.weaponDetection()
```

### 3️⃣ Compilar y Probar

```bash
./gradlew build
./gradlew installDebug
```

---

## ✅ Verificación

Deberías ver:
- ✅ Barra de progreso aparece cuando detecta armas
- ✅ Texto: "Detecting weapon..." (o "gun", "knife", "rifle")
- ✅ Alerta se envía después de 5 frames consecutivos
- ✅ Firebase recibe alerta con `type: "robbery"` y `priority: "high"`

---

## 🔧 Ajustes Rápidos

### Si hay MUCHOS falsos positivos:

```kotlin
// AlertConfig.kt - weaponDetection()
minConfidence = 0.85f,      // Subir de 0.7 a 0.85
framesThreshold = 8,        // Subir de 5 a 8
```

### Si NO detecta armas reales:

```kotlin
// AlertConfig.kt - weaponDetection()
minConfidence = 0.60f,      // Bajar de 0.7 a 0.60
framesThreshold = 3,        // Bajar de 5 a 3
```

---

## 🐛 Troubleshooting

### Problema: No carga el modelo

```
Error: "weapon_detection.tflite not found"
```

**Solución**:
1. Verificar que el archivo está en `app/src/main/assets/weapon_detection.tflite`
2. Limpiar proyecto: `./gradlew clean`
3. Rebuild: `./gradlew build`

### Problema: No detecta nada

```
No aparece "Detecting weapon..."
```

**Solución**:
1. Verificar que las clases del modelo coinciden con el allowList
2. Probar con `minConfidence = 0.5f` temporalmente
3. Revisar Logcat para errores del modelo

### Problema: Detecta todo como arma

```
Muchos falsos positivos
```

**Solución**:
1. Aumentar `minConfidence` a 0.80
2. Aumentar `framesThreshold` a 10
3. Verificar que el modelo es de calidad

---

## 📦 Modelos Alternativos (Si el de Roboflow no funciona)

### Opción 2: Kaggle

```bash
https://www.kaggle.com/datasets/search?q=weapon+detection+tflite
# Buscar modelos .tflite ya convertidos
```

### Opción 3: YOLOv5 Pre-entrenado

```bash
https://github.com/ultralytics/yolov5/releases
# Descargar yolov5s.pt
# Convertir a TFLite (instrucciones en WEAPON_DETECTION_GUIDE.md)
```

### Opción 4: Usar modelo base con fine-tuning

```bash
# Usar mobilenetv1.tflite actual
# Cambiar solo las clases permitidas
# Menor precisión pero funciona de inmediato
```

---

## 🎯 Siguiente Paso

Una vez funcionando, ve a `WEAPON_DETECTION_GUIDE.md` para:
- Entrenar modelo personalizado
- Optimizar performance
- Agregar más tipos de armas
- Mejorar precisión

---

**Tiempo estimado total**: 5-10 minutos
**Dificultad**: Fácil (solo 3 cambios de código)
