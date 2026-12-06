package com.example.multicam.util

import java.net.InetSocketAddress
import java.net.Socket

object Ports {

    /** Проверяет, отвечает ли кто-то по адресу и порту. Возвращает текст результата. */
    fun probe(ip: String, port: Int, timeoutMs: Int = 1500): String {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
            }
            "открыт"
        } catch (e: java.net.SocketTimeoutException) {
            "нет ответа (таймаут)"
        } catch (e: java.net.ConnectException) {
            "отказ (порт закрыт)"
        } catch (e: java.net.NoRouteToHostException) {
            "адрес недоступен"
        } catch (e: Exception) {
            "ошибка: ${e.javaClass.simpleName}"
        }
    }
}
