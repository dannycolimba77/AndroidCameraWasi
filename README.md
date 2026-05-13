# WasiCamara (AndroidCameraWasi)

> Aplicación Android de cámara con modelos de IA on-device para detección en tiempo real de amenazas a la seguridad ciudadana — armas (YOLOv11), posturas (MLKit Pose) y gritos (YAMNet).

[![Android](https://img.shields.io/badge/Android-CameraX-3DDC84?logo=android)](https://developer.android.com/jetpack/androidx/releases/camera)
[![TensorFlow Lite](https://img.shields.io/badge/TFLite-2.16.1-FF6F00?logo=tensorflow)](https://www.tensorflow.org/lite)
[![License](https://img.shields.io/badge/license-Proprietary-red)](#licencia)

---

## Tabla de contenidos

1. [Descripción](#descripción)
2. [Stack tecnológico](#stack-tecnológico)
3. [Arquitectura y diseño](#arquitectura-y-diseño)
4. [Modelos de IA](#modelos-de-ia)
5. [Flujo de respuesta ante incidentes](#flujo-de-respuesta-ante-incidentes)
6. [Especificación de la API](#especificación-de-la-api)
7. [Prerrequisitos](#prerrequisitos)
8. [Instalación y desarrollo](#instalación-y-desarrollo)
9. [Licencias de terceros (Open Source Notices)](#licencias-de-terceros-open-source-notices)
10. [Licencia](#licencia)

---

## Descripción

**WasiCamara** (repositorio `AndroidCameraWasi`) es una aplicación Android de cámara que utiliza inteligencia artificial para detectar armas, personas y posturas de peligro en tiempo real. El sistema automatiza la respuesta ante incidentes mediante la generación de alertas, transmisión de video en vivo y almacenamiento de evidencias en la nube, gestionando todo el flujo desde la detección hasta el reporte del evento.

- **Repositorio:** `github.com/WasiProtect/AndroidCameraWasi`
- **Rama:** `danny_branch`
- **Commit (HEAD):** `558fcf468e3bc1f4510ed0eb62f20e4312ac6ff8`

---

## Stack tecnológico

| Categoría             | Tecnología                                |
|-----------------------|-------------------------------------------|
| Lenguaje              | Kotlin / Java                             |
| Plataforma            | Android (Jetpack CameraX)                 |
| Inferencia local      | TensorFlow Lite 2.16.1                    |
| Modelo de visión      | YOLOv11 Nano (fine-tuned)                 |
| Modelo de audio       | YAMNet (fine-tuned, clasificación de gritos) |
| Modelo de pose        | Google ML Kit Pose Detection 18.0.0-beta5 |
| Agente validador      | Google Generative AI (Gemini 0.9.0)       |
| Streaming en vivo     | Amazon IVS Broadcast 1.38.0               |
| Mensajería            | RabbitMQ AMQP Client (Java) 5.21.0        |
| Cliente HTTP          | Retrofit 2.9.0 + OkHttp 4.12.0            |
| Servicios AWS         | Amplify Framework 2.30.0 (Auth + Storage) |

---

## Arquitectura y diseño

El aplicativo utiliza una **arquitectura de capas (Clean Architecture)** que separa la interfaz de usuario, la lógica de negocio y el manejo de datos. Su núcleo es un motor de procesamiento de video en tiempo real que ejecuta una cadena de inteligencia artificial para detectar personas, armas y audio.

Una vez confirmada una amenaza mediante el uso de un agente intermedio de Inteligencia Artificial (Gemini), la aplicación coordina automáticamente tres acciones:

1. Informa al servidor central (Backend).
2. Inicia una transmisión de video en vivo (Amazon IVS).
3. Sincroniza los eventos de seguridad mediante un sistema de mensajería (RabbitMQ).

---

## Modelos de IA

### A. Modelo de Detección de Armas (Objetos)

- **Arquitectura:** YOLOv11 Nano
- **Clases:** `guns`, `knife` (armas de fuego y armas blancas)
- **Entrenamiento:** Fine-tuning en [Ultralytics Hub](https://hub.ultralytics.com/) sobre modelo pre-entrenado.
- **Dataset:** ~12,000 imágenes etiquetadas de Roboflow:
  - [Guns_n_knives](https://universe.roboflow.com/)
  - [Knife-detection](https://universe.roboflow.com/)
  - [Violence-weapon-detection](https://universe.roboflow.com/)
- **Métrica:** mAP **0.84**
- **Implementación:** Exportado a `.tflite` (TensorFlow Lite) para inferencia local on-device, garantizando privacidad y funcionamiento sin dependencia de conexión a internet.

### B. Clasificación de Audio (Detección de Gritos)

- **Arquitectura:** YAMNet (clasificación acústica) con fine-tuning.
- **Salida:** Distingue entre gritos humanos de ayuda y sonidos ambientales urbanos.
- **Dataset:** [Audio Dataset of Scream and Non-Scream](https://www.kaggle.com/) (Kaggle).
- **Implementación:** Inferencia local continua vía TensorFlow Lite, analizando el flujo de audio del entorno sin envío a servidores externos.

### C. Detección de Posturas (MLKit)

- **Componente:** [Google ML Kit Pose Detection](https://developers.google.com/ml-kit/vision/pose-detection)
- **Procesamiento:** Local en dispositivo.
- **Uso:** Identificación de posturas de peligro asociadas a situaciones de inseguridad.

---

## Flujo de respuesta ante incidentes

Cuando el sistema valida una situación de inseguridad, activa un protocolo automático de dos frentes:

### 1. Reporte y registro
Envía la ubicación exacta y el tipo de anomalía al servidor para notificar y alertar a usuarios.

### 2. Transmisión y control
Solicita credenciales de seguridad para iniciar un streaming de video en vivo. La comunicación se sincroniza en tiempo real mediante colas de eventos (RabbitMQ), permitiendo que el sistema sepa cuándo iniciar o detener la grabación.

---

## Especificación de la API

La aplicación se comunica con `wasiprotect-backend` (Railway) mediante una interfaz API REST. Incorpora mecanismos de tolerancia a fallos (reintentos automáticos) para garantizar el registro de alertas críticas en condiciones de conexión inestable.

| Método | Ruta                                                                | Descripción                                                  |
|--------|---------------------------------------------------------------------|--------------------------------------------------------------|
| POST   | `/devices`                                                           | Registrar un nuevo dispositivo en el sistema                 |
| PATCH  | `/devices/{id}/location`                                             | Actualizar la ubicación geográfica del dispositivo           |
| POST   | `/device-anomalies`                                                  | Reportar una anomalía de seguridad detectada                 |
| POST   | `/streaming-channels`                                                | Crear un nuevo canal de transmisión en Amazon IVS            |
| GET    | `/streaming-channels/{id}`                                           | Obtener credenciales y URLs de transmisión del canal         |
| PUT    | `/started-streaming-channels/devices/{deviceId}/threats/{threatId}`  | Notificar el inicio de una transmisión por amenaza           |
| PUT    | `/stopped-streaming-channels/devices/{deviceId}/threats/{threatId}`  | Notificar el fin de la transmisión de la amenaza             |

---

## Prerrequisitos

- **Android Studio** Hedgehog o superior
- **Android SDK** API 24+ (Android 7.0+)
- **JDK** 17 o superior
- Cuenta AWS con servicios IVS, S3 y Cognito habilitados
- Backend `wasiprotect-backend` accesible
- Modelos `.tflite` de YOLOv11 y YAMNet ubicados en `app/src/main/assets/`

---

## Instalación y desarrollo

```bash
# Clonar el repositorio
git clone https://github.com/WasiProtect/AndroidCameraWasi.git
cd AndroidCameraWasi
git checkout danny_branch

# Configurar local.properties con AWS y backend
# (ver sección de variables)

# Compilar
./gradlew assembleDebug

# Instalar en dispositivo conectado
./gradlew installDebug
```

### Variables de configuración

Configurar en `local.properties` (o build flavors):

```properties
API_BASE_URL=https://wasiprotectbackend-production.up.railway.app/api
AWS_REGION=us-east-1
AWS_S3_BUCKET=wasiopbucket
RABBITMQ_HOST=...
RABBITMQ_PORT=5672
GEMINI_API_KEY=...
```

---

## Licencias de terceros (Open Source Notices)

Este proyecto utiliza librerías de código abierto. Las siguientes dependencias requieren atribución conforme a sus licencias (Apache-2.0, MIT, MPL-2.0). Se preservan los avisos de copyright originales.

### Inteligencia artificial y modelos

- [YOLOv11](https://github.com/ultralytics/ultralytics) — AGPL-3.0 / Enterprise (Ultralytics)
- [TensorFlow Lite](https://www.tensorflow.org/lite) — Apache-2.0
- [Google Generative AI (Gemini)](https://ai.google.dev/) — Apache-2.0
- [Google ML Kit Pose Detection](https://developers.google.com/ml-kit/vision/pose-detection) — Google Terms of Service / Apache-2.0
- [YAMNet](https://tfhub.dev/google/yamnet/1) — Apache-2.0

### Captura de video y procesamiento

- [Android CameraX](https://developer.android.com/jetpack/androidx/releases/camera) — Apache-2.0

### Streaming en vivo

- [Amazon IVS Broadcast SDK](https://docs.aws.amazon.com/ivs/latest/userguide/broadcast.html) — Propietaria (AWS Service Terms)

### Comunicación HTTP y mensajería

- [Retrofit](https://square.github.io/retrofit/) — Apache-2.0
- [OkHttp](https://square.github.io/okhttp/) — Apache-2.0
- [RabbitMQ Java AMQP Client](https://www.rabbitmq.com/java-client.html) — Apache-2.0 / MPL-2.0

### Servicios AWS

- [Amplify Framework for Android](https://docs.amplify.aws/lib/q/platform/android/) — Apache-2.0

### Servicios SaaS y APIs externas

- [Amazon Interactive Video Service (IVS)](https://aws.amazon.com/ivs/) — Términos de AWS
- [Google AI / Gemini API](https://ai.google.dev/) — Términos de Google AI
- [Ultralytics Hub](https://hub.ultralytics.com/) — Términos de Ultralytics

### Notas legales

- **YOLOv11 — PUNTO CRÍTICO:** La versión Open Source se distribuye bajo [AGPL-3.0](https://www.gnu.org/licenses/agpl-3.0.html), una licencia copyleft fuerte que puede obligar a la liberación pública del código fuente del producto si se distribuye u ofrece como servicio. Para uso comercial privado, este proyecto contempla la transición a una [Licencia Enterprise (Comercial)](https://www.ultralytics.com/license) del proveedor Ultralytics.
- Las dependencias bajo **Apache-2.0** requieren preservar avisos de copyright y, cuando aplique, el archivo `NOTICE` en distribuciones binarias.
- **Amazon IVS Broadcast SDK** es código propietario de AWS; su uso comercial está sujeto a los [Términos de Servicio de AWS](https://aws.amazon.com/service-terms/) y al SLA correspondiente.

---

## Modelos de IA propios

Los pesos resultantes del fine-tuning de YOLOv11 (detección de armas) y YAMNet (clasificación de gritos) son activos del titular (**© 2025 WasiProtect**). Se distribuyen empaquetados como archivos `.tflite` para inferencia local en el dispositivo, garantizando privacidad e independencia de internet.

---

## Licencia

© 2025 WasiProtect. Todos los derechos reservados. Código propietario.

La aplicación AndroidCameraWasi (código fuente del cliente, modelos `.tflite` propios y diseño del flujo de respuesta) son propiedad intelectual de WasiProtect. Su uso, distribución o modificación requiere autorización expresa del titular.
