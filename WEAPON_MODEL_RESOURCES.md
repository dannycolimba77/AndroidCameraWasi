# 🔫 Recursos de Modelos y Datasets para Detección de Armas

## 📥 Modelos Pre-entrenados Listos para Usar

### 🌟 Opción 1: Roboflow Universe (MEJOR OPCIÓN)

#### Weapon Detection v1
- **Link**: https://universe.roboflow.com/weapon-detection/weapon-detection-vhvws
- **Clases**: gun, knife, rifle
- **Dataset**: 15,000+ imágenes
- **Precisión**: ~85%
- **Formato**: TFLite nativo
- **Licencia**: Open source
- **Descarga**: Directa en formato TFLite

**Cómo descargar**:
```bash
1. Crear cuenta gratis en Roboflow
2. Ir al link de arriba
3. Click "Download Dataset"
4. Seleccionar "TensorFlow Lite"
5. Descargar ZIP
6. Extraer weapon_detection.tflite
```

#### Weapon Detection v2 (Mejorado)
- **Link**: https://universe.roboflow.com/gun-detection-q7uxy/gun-detection-fkw6g
- **Clases**: pistol, rifle, shotgun, knife
- **Dataset**: 20,000+ imágenes
- **Precisión**: ~88%
- **Formato**: TFLite nativo

#### Gun & Knife Detection
- **Link**: https://universe.roboflow.com/new-workspace-qkqwr/gun-and-knife-detection
- **Clases**: gun, knife
- **Dataset**: 8,000+ imágenes
- **Precisión**: ~82%
- **Formato**: TFLite nativo

---

### 📦 Opción 2: Kaggle Datasets

#### Weapon Detection Dataset
- **Link**: https://www.kaggle.com/datasets/atulyakumar98/weapon-detection-dataset
- **Clases**: handgun, rifle, knife
- **Dataset**: 12,000 imágenes
- **Formato**: Requiere conversión a TFLite
- **Incluye**: Anotaciones en YOLO format

**Proceso**:
```bash
1. Descargar dataset de Kaggle
2. Entrenar modelo con TensorFlow/YOLO
3. Convertir a TFLite
# Ver sección "Entrenar Modelo" abajo
```

#### Gun Object Detection
- **Link**: https://www.kaggle.com/datasets/issaisasank/guns-object-detection
- **Clases**: gun
- **Dataset**: 3,000 imágenes
- **Formato**: VOC format

---

### 🤖 Opción 3: TensorFlow Hub

#### SSD MobileNet V2 (Base para fine-tuning)
- **Link**: https://tfhub.dev/tensorflow/lite-model/ssd_mobilenet_v1/1/metadata/2
- **Descripción**: Modelo base pre-entrenado en COCO
- **Uso**: Fine-tuning con dataset de armas
- **Ventaja**: Muy optimizado para móvil

**Proceso**:
```python
# Descargar modelo base
model = tf.keras.models.load_model('ssd_mobilenet_v2_fpnlite_320x320_coco17_tpu-8')

# Fine-tune con dataset de armas
# Ver "WEAPON_TRAINING_NOTEBOOK.md"
```

---

### 🎯 Opción 4: GitHub Pre-trained Models

#### YOLOv5 Weapon Detection
- **Link**: https://github.com/nicknochnack/RealTimeObjectDetection
- **Clases**: gun, knife
- **Formato**: PyTorch → Convertir a TFLite

**Conversión**:
```bash
# Clonar repo
git clone https://github.com/ultralytics/yolov5
cd yolov5

# Convertir a TFLite
python export.py --weights weapon_detection.pt --include tflite
```

#### TFLite Models Collection
- **Link**: https://github.com/tensorflow/examples/tree/master/lite/examples/object_detection
- **Descripción**: Ejemplos oficiales de TensorFlow
- **Incluye**: Scripts de conversión

---

## 📚 Datasets para Entrenar Tu Propio Modelo

### Dataset 1: Open Images Dataset V7

**Clases disponibles**:
- /m/083vt (handgun)
- /m/04zpv (rifle)
- /m/04ctx (knife)

**Link**: https://storage.googleapis.com/openimages/web/index.html

**Cantidad**:
- Handgun: ~5,000 imágenes
- Rifle: ~2,000 imágenes
- Knife: ~8,000 imágenes

**Descargar**:
```bash
# Usar OIDv6 Downloader
pip install oidv6
oidv6 downloader --classes 'Handgun' 'Rifle' 'Knife' --type_csv train --limit 5000
```

---

### Dataset 2: COCO Dataset (Subset)

**Link**: https://cocodataset.org/

**Clases**:
- knife (ID: 49)
- No incluye guns directamente

**Descarga selectiva**:
```python
from pycocotools.coco import COCO
coco = COCO('annotations/instances_train2017.json')
knife_ids = coco.getCatIds(catNms=['knife'])
img_ids = coco.getImgIds(catIds=knife_ids)
# Descargar solo imágenes con cuchillos
```

---

### Dataset 3: Custom Datasets en GitHub

#### Weapon Detection Image Dataset
- **Link**: https://github.com/ari-dasci/OD-WeaponDetection
- **Paper**: "Weapon detection in surveillance videos: A systematic review"
- **Clases**: pistol, rifle, knife
- **Imágenes**: 20,000+
- **Calidad**: Alta, anotado profesionalmente

#### Gun Detection Dataset
- **Link**: https://github.com/yukitsuji/Gun_detection
- **Clases**: gun
- **Imágenes**: 5,000+
- **Anotaciones**: YOLO format

---

### Dataset 4: Generación Sintética (Avanzado)

**Unity Perception Package**:
```
Genera imágenes sintéticas de armas en 3D
- Control total de ángulos, luz, fondos
- 10,000+ imágenes en 1 hora
- Anotaciones automáticas
```

**Link**: https://github.com/Unity-Technologies/com.unity.perception

---

## 🛠️ Herramientas para Crear Dataset Propio

### 1. Roboflow (RECOMENDADO)

**Link**: https://roboflow.com/

**Características**:
- ✅ Anotación online (no instalar nada)
- ✅ Augmentation automático (rotate, flip, zoom)
- ✅ Exportación a 50+ formatos
- ✅ Entrenamiento en la nube
- ✅ Gratis hasta 10,000 imágenes

**Flujo**:
```bash
1. Subir imágenes a Roboflow
2. Anotar con bounding boxes
3. Aplicar augmentation (3x más datos)
4. Generar dataset
5. Entrenar modelo
6. Exportar a TFLite
```

---

### 2. LabelImg (Desktop)

**Link**: https://github.com/heartexlabs/labelImg

**Ventajas**:
- ✅ Gratis y open source
- ✅ Offline
- ✅ Rápido para anotar
- ✅ Exporta a YOLO, VOC, COCO

**Instalación**:
```bash
pip install labelImg
labelImg
```

---

### 3. CVAT (Online)

**Link**: https://cvat.org/

**Características**:
- ✅ Open source
- ✅ Interfaz profesional
- ✅ Auto-anotación con IA
- ✅ Colaborativo

---

### 4. VGG Image Annotator (Simple)

**Link**: https://www.robots.ox.ac.uk/~vgg/software/via/

**Ventajas**:
- ✅ Funciona en navegador
- ✅ No requiere cuenta
- ✅ Exporta JSON

---

## 🎓 Entrenar Modelo desde Cero

### Opción A: Roboflow AutoML (Más Fácil)

```bash
# Pasos:
1. Subir dataset a Roboflow
2. Click "Train with Roboflow"
3. Seleccionar "Object Detection (Fast)"
4. Esperar 1-2 horas
5. Descargar modelo TFLite

# Gratis: 1 entrenamiento/mes
# Pago: $49/mes entrenamiento ilimitado
```

---

### Opción B: Google Colab (Gratis)

**Notebook completo** (Guardar como `weapon_training.ipynb`):

```python
# 1. Instalar dependencias
!pip install tensorflow==2.13.0
!pip install tensorflow-datasets
!pip install pycocotools

# 2. Preparar dataset
from tensorflow_examples.lite.model_maker.core.data_util.object_detector_dataloader import DataLoader

train_data = DataLoader.from_pascal_voc('train_dataset', 'train_annotations')
val_data = DataLoader.from_pascal_voc('val_dataset', 'val_annotations')

# 3. Entrenar modelo
from tflite_model_maker import object_detector

model = object_detector.create(
    train_data,
    model_spec='efficientdet_lite0',
    batch_size=8,
    epochs=50,
    validation_data=val_data
)

# 4. Evaluar
loss, accuracy = model.evaluate(val_data)
print(f'Loss: {loss}, Accuracy: {accuracy}')

# 5. Exportar a TFLite
model.export(export_dir='/content/weapon_model')

# 6. Descargar
from google.colab import files
files.download('/content/weapon_model/model.tflite')
```

**Link al notebook**: [Crear después si el usuario lo necesita]

---

### Opción C: Teachable Machine (Rápido pero limitado)

**Link**: https://teachablemachine.withgoogle.com/train/image

**Pasos**:
```bash
1. Ir al link
2. Click "Image Project"
3. Crear clases: gun, knife, rifle
4. Subir 50+ imágenes por clase
5. Click "Train Model"
6. Esperar 5-10 minutos
7. Export → TensorFlow Lite
```

**Limitaciones**:
- ❌ Clasificación, no detección (no hay bounding boxes)
- ❌ Máximo 1,000 imágenes
- ✅ Bueno para prototipos rápidos

---

## 📊 Comparación de Opciones

| Método | Tiempo | Costo | Precisión | Dificultad |
|--------|--------|-------|-----------|-----------|
| Roboflow Pre-trained | 5 min | Gratis | 85% | ⭐ Fácil |
| Kaggle Dataset + Transfer Learning | 2 hrs | Gratis | 88% | ⭐⭐ Medio |
| Google Colab Custom Training | 4 hrs | Gratis | 90% | ⭐⭐⭐ Avanzado |
| Roboflow AutoML | 2 hrs | $49 | 92% | ⭐ Fácil |
| Dataset Propio + Training | Semanas | Gratis | 95%+ | ⭐⭐⭐⭐ Experto |

---

## 🎯 Recomendación por Caso de Uso

### Quiero probar AHORA (hoy):
→ **Roboflow Universe pre-trained**
- Descargar modelo listo
- 5 minutos de setup
- 85% precisión

### Necesito mejor precisión (1 semana):
→ **Kaggle Dataset + Transfer Learning**
- Descargar dataset grande
- Fine-tune modelo existente
- 88-90% precisión

### Producción real (1 mes):
→ **Dataset propio + Custom training**
- Recolectar imágenes de tu entorno
- Anotar con Roboflow
- Entrenar modelo personalizado
- 92-95% precisión

---

## 🔗 Links Útiles

### Tutoriales

1. **TFLite Object Detection Tutorial**
   - https://www.tensorflow.org/lite/examples/object_detection/overview

2. **Roboflow Guide**
   - https://docs.roboflow.com/

3. **YOLO to TFLite Conversion**
   - https://github.com/ultralytics/yolov5/wiki/TFLite-Export

### Communities

1. **r/computervision** (Reddit)
   - https://reddit.com/r/computervision

2. **TensorFlow Forum**
   - https://discuss.tensorflow.org/

3. **Roboflow Community**
   - https://discuss.roboflow.com/

---

## 💡 Tips para Mejores Resultados

### Al Elegir Modelo:

1. **Verifica las clases**
   ```bash
   # Asegúrate que el modelo detecta exactamente lo que necesitas
   Classes: ["gun", "knife", "rifle"] ✅
   Classes: ["weapon"] ❌ (muy genérico)
   ```

2. **Revisa el dataset**
   ```bash
   # Más imágenes = mejor
   5,000+ imágenes ✅
   500 imágenes ❌
   ```

3. **Prueba en tu contexto**
   ```bash
   # Dataset de cámaras de seguridad ✅
   # Dataset de películas ❌
   ```

### Al Entrenar:

1. **Balancea las clases**
   ```bash
   gun: 2,000 imágenes ✅
   knife: 1,800 imágenes ✅
   rifle: 200 imágenes ❌ (muy poco)
   ```

2. **Usa augmentation**
   ```bash
   - Rotación: ±15°
   - Zoom: 90-110%
   - Flip horizontal
   - Brillo: ±20%
   ```

3. **Divide correctamente**
   ```bash
   Train: 70%
   Validation: 20%
   Test: 10%
   ```

---

## 🚀 Empezar Ahora - 3 Pasos

### 1. Descargar modelo pre-trained

```bash
https://universe.roboflow.com/weapon-detection/weapon-detection-vhvws
→ Download → TFLite → weapon_detection.tflite
```

### 2. Colocar en assets

```bash
app/src/main/assets/weapon_detection.tflite
```

### 3. Cambiar código (ver QUICK_WEAPON_SETUP.md)

---

**¿Necesitas ayuda?** Pregúntame:
- ¿No encuentras un modelo?
- ¿Quieres entrenar uno custom?
- ¿Problemas con conversión?

**Última actualización**: 28 de Enero, 2025
