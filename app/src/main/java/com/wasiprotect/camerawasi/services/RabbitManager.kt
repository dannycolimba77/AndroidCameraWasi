package com.wasiprotect.camerawasi.services

import android.util.Log
import com.rabbitmq.client.*
import kotlinx.coroutines.*
import java.util.UUID


class RabbitManager {

    interface StreamingEventListener {
        fun onStreamingStarted(channelId: String?, ingestUrl: String?)
        fun onStreamingStopped()
    }
    companion object{
        private var TAG = "RabbitManager"
    }

    private var serviceJob: Job? = null
    var streamingEventListener: StreamingEventListener? = null
    private var activeChannel: Channel? = null
    private var currentDeviceId: String? = null

    fun startService() {
        Log.d(TAG, "Solicitando inicio del servicio RabbitMQ...")
        serviceJob = CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            try {
                initService()
            } catch (e: Exception) {
                Log.e(TAG, "Error crítico en el servicio RabbitMQ", e)
            }
        }
    }

    fun stopService() {
        Log.d(TAG, "Deteniendo servicio RabbitMQ...")
        serviceJob?.cancel()
        serviceJob = null
    }

    suspend fun initService() = withContext(Dispatchers.IO) {
        val deviceId = System.getenv("DEVICE_ID") ?: "rFFKJ3va53N3Arjfp0sbb"
        val amqpUrl = System.getenv("RABBITMQ_URL")
            ?: "amqp://ZoRQS0HufNg1IkYR:4fytmMUd8_4tbeIF5cqSWi2irYw64U5j@ballast.proxy.rlwy.net:11254"

        Log.d(TAG, "Iniciando servicio RabbitMQ...")
        Log.d(TAG, "Device ID: $deviceId")
        Log.d(TAG, "AMQP URL configurada")

        val exchange = "domain_events"

        try {
            val connection = createConnection(amqpUrl, deviceId)
            activeChannel = connection.createChannel()
            currentDeviceId = deviceId

            val queue = createTemporaryQueue(activeChannel!!, exchange)

            listen(activeChannel!!, queue, deviceId)

            Log.i(TAG, "Servicio RabbitMQ iniciado correctamente - Escuchando eventos...")

            while (isActive) {
                delay(60_000)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error al inicializar el servicio RabbitMQ", e)
        }
    }

    private fun createConnection(url: String, deviceId: String): Connection {
        Log.d(TAG, "Intentando conectar a RabbitMQ...")
        try {
            val factory = ConnectionFactory()
            factory.setUri(url)
            val connection = factory.newConnection("device-$deviceId")
            Log.i(TAG, "Conexión establecida exitosamente con device-$deviceId")
            return connection
        } catch (e: Exception) {
            Log.e(TAG, "Error al crear conexión RabbitMQ", e)
            throw e
        }
    }

    private fun createTemporaryQueue(channel: Channel, exchange: String): String {
        Log.d(TAG, "Configurando exchange y cola temporal...")
        try {
            channel.exchangeDeclare(exchange, "topic", true)
            Log.d(TAG, "Exchange '$exchange' declarado exitosamente")

            val queue = channel.queueDeclare(
                "device.temp.${UUID.randomUUID()}",
                false,
                true,
                true,
                null
            ).queue

            Log.d(TAG, "Cola temporal creada: $queue")

            channel.queueBind(queue, exchange, "monitoring.streaming_channel.streaming_started")
            channel.queueBind(queue, exchange, "monitoring.streaming_channel.streaming_stopped")

            Log.i(TAG, "Bindings de cola configurados exitosamente")
            return queue
        } catch (e: Exception) {
            Log.e(TAG, "Error al configurar cola temporal", e)
            throw e
        }
    }

    private fun listen(channel: Channel, queue: String, deviceId: String) {
        Log.d(TAG, "Configurando consumer para la cola: $queue")
        
        val deliver = DeliverCallback { _, delivery ->
            val json = String(delivery.body)
            Log.d(TAG, "Mensaje recibido de longitud: ${json.length}")
            Log.v(TAG, "Contenido del mensaje: $json")
            handleEvent(json, deviceId)
        }

        try {
            channel.basicConsume(queue, true, deliver, CancelCallback { consumerTag ->
                Log.w(TAG, "Consumer cancelado: $consumerTag")
            })
            Log.i(TAG, "Consumer configurado exitosamente, esperando mensajes...")
        } catch (e: Exception) {
            Log.e(TAG, "Error al configurar consumer", e)
            throw e
        }
    }

    private fun handleEvent(json: String, deviceId: String) {
        val eventDeviceId = extract(json, "deviceId")
        
        if (eventDeviceId == null) {
            Log.w(TAG, "Evento sin deviceId encontrado")
            return
        }

        Log.d(TAG, "Evento recibido - deviceId: $eventDeviceId, esperado: $deviceId")

        if (eventDeviceId != deviceId) {
            Log.d(TAG, "Evento para dispositivo diferente, ignorando")
            return
        }

        // Extraer el id de attributes
        val channelId = extractFromAttributes(json, "id")
        Log.d(TAG, "ID extraído de attributes: $channelId")

        when {
            json.contains("monitoring.streaming_channel.streaming_started") -> {
                Log.i(TAG, "Evento de streaming iniciado detectado - ID: $channelId")
                startStreamEvent(json, channelId)
            }

            json.contains("monitoring.streaming_channel.streaming_stopped") -> {
                Log.i(TAG, "Evento de streaming detenido detectado")
                stopStreamEvent(json)
            }
            
            else -> {
                Log.w(TAG, "Tipo de evento no reconocido")
            }
        }
    }

    private fun startStreamEvent(json: String, channelId: String?) {
        val ingest = extract(json, "ingestUrl")
        val playback = extract(json, "playbackUrl")
        // Notificar al listener (ViewModel)
        streamingEventListener?.onStreamingStarted(channelId, ingest)
        Log.i(TAG, "Iniciando streaming - ID: $channelId, ingest: $ingest, playback: $playback")
    }

    private fun stopStreamEvent(json: String) {
        Log.i(TAG, "Deteniendo streaming")
        stopStreaming()
    }

    private fun startStreaming(ingestUrl: String?, playbackUrl: String?) {
        Log.i(TAG, "START STREAM -> ingest=$ingestUrl playback=$playbackUrl")
        println("START STREAM -> ingest=$ingestUrl playback=$playbackUrl")
    }

    private fun stopStreaming() {
        Log.i(TAG, "STOP STREAM")
        println("STOP STREAM")
    }

    private fun extract(json: String, key: String): String? {
        val r = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"")
        return r.find(json)?.groupValues?.getOrNull(1)
    }

    private fun extractFromAttributes(json: String, key: String): String? {
        // Buscar el objeto attributes completo, incluyendo objetos anidados
        val attributesRegex = Regex("\"attributes\"\\s*:\\s*\\{")
        val attributesStart = attributesRegex.find(json)?.range?.last ?: return null

        // Encontrar el final del objeto attributes contando llaves
        var braceCount = 1
        var currentIndex = attributesStart + 1
        var attributesEnd = -1

        while (currentIndex < json.length && braceCount > 0) {
            when (json[currentIndex]) {
                '{' -> braceCount++
                '}' -> {
                    braceCount--
                    if (braceCount == 0) {
                        attributesEnd = currentIndex
                    }
                }
            }
            currentIndex++
        }

        if (attributesEnd == -1) return null

        // Extraer el contenido completo de attributes
        val attributesContent = json.substring(attributesStart + 1, attributesEnd)
        Log.d(TAG, "Contenido de attributes extraído: $attributesContent")

        // Buscar la clave específica dentro de attributes
        val keyRegex = Regex("\"$key\"\\s*:\\s*\"([^\"]*)\"")
        val keyMatch = keyRegex.find(attributesContent)
        val result = keyMatch?.groupValues?.getOrNull(1)

        Log.d(TAG, "Valor de '$key' extraído de attributes: $result")
        return result
    }

    fun notifyStreamStarted(channelId: String, ingestUrl: String, playbackUrl: String) {
        val deviceId = currentDeviceId ?: return
        val channel = activeChannel

        if (channel != null && channel.isOpen) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val exchange = "domain_events"
                    val routingKey = "monitoring.streaming_channel.streaming_started"
                    
                    val message = """
                        {
                            "type": "monitoring.streaming_channel.streaming_started",
                            "deviceId": "$deviceId",
                            "attributes": {
                                "id": "$channelId",
                                "ingestUrl": "$ingestUrl",
                                "playbackUrl": "$playbackUrl"
                            }
                        }
                    """.trimIndent()
                    
                    channel.basicPublish(exchange, routingKey, null, message.toByteArray())
                    Log.i(TAG, "Notificación publicada a RabbitMQ: ingest=$ingestUrl, playback=$playbackUrl")
                } catch (e: Exception) {
                    Log.e(TAG, "Error publicando notificación a RabbitMQ", e)
                }
            }
        } else {
            Log.w(TAG, "No se puede publicar porque el canal de RabbitMQ no está abierto")
        }
    }

    fun notifyStreamStopped(channelId: String) {
        val deviceId = currentDeviceId ?: return
        val channel = activeChannel

        if (channel != null && channel.isOpen) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val exchange = "domain_events"
                    val routingKey = "monitoring.streaming_channel.streaming_stopped"
                    
                    val message = """
                        {
                            "type": "monitoring.streaming_channel.streaming_stopped",
                            "deviceId": "$deviceId",
                            "attributes": {
                                "id": "$channelId"
                            }
                        }
                    """.trimIndent()
                    
                    channel.basicPublish(exchange, routingKey, null, message.toByteArray())
                    Log.i(TAG, "Notificación publicada a RabbitMQ: stream_stopped para channelId=$channelId")
                } catch (e: Exception) {
                    Log.e(TAG, "Error publicando notificación de stop a RabbitMQ", e)
                }
            }
        } else {
            Log.w(TAG, "No se puede publicar el stop porque el canal de RabbitMQ no está abierto")
        }
    }
}