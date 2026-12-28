package com.lumestar.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Mantém os downloads vivos com o app em segundo plano (serviço em primeiro plano do tipo "dataSync"):
 * notificação com o filme, progresso, velocidade e o botão Cancelar. Para sozinho quando não há mais downloads.
 * O trabalho em si está em [Baixados]; este serviço só segura o processo e mostra o andamento.
 */
class BaixarServico : Service() {
    private var trava: PowerManager.WakeLock? = null
    private var wifi: android.net.wifi.WifiManager.WifiLock? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ligado = true
        Baixados.init(this) // o Android pode recriar o serviço sem abrir o app: retoma a fila
        try { trava = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LumeStar:baixar").apply { setReferenceCounted(false); acquire(6 * 3600_000L) } } catch (e: Throwable) {}
        try { @Suppress("DEPRECATION") wifi = (applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager).createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "LumeStar:baixar").apply { setReferenceCounted(false); acquire() } } catch (e: Throwable) {}
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i?.action == CANCELAR) i.getStringExtra("id")?.let { Baixados.cancelar(it) }
        val n = notificacao(this)
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, n)
        } catch (e: Throwable) { android.util.Log.w("LumeStar", "download sem primeiro plano: $e") }
        if (Baixados.lista.none { it.ativo }) { stopForeground(true); stopSelf() }
        return START_STICKY
    }

    override fun onDestroy() {
        try { trava?.release() } catch (e: Throwable) {}
        try { wifi?.release() } catch (e: Throwable) {}
        super.onDestroy()
    }

    companion object {
        private const val ID = 4207
        private const val CANAL = "downloads"
        const val CANCELAR = "com.lumestar.tv.CANCELAR_DOWNLOAD"
        @Volatile private var ligado = false

        fun garantir(c: Context) {
            if (ligado || Baixados.lista.none { it.ativo }) return
            ligado = true
            try {
                val i = Intent(c, BaixarServico::class.java)
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
            } catch (e: Throwable) { ligado = false; android.util.Log.w("LumeStar", "não iniciou o serviço de download: $e") }
        }

        fun parar(c: Context) {
            if (!ligado) return
            ligado = false
            try { c.stopService(Intent(c, BaixarServico::class.java)) } catch (e: Throwable) {}
        }

        /** Atualiza a notificação (chamado a cada mudança de progresso). */
        fun atualizar(c: Context) {
            if (!ligado) return
            if (Baixados.lista.none { it.ativo }) { parar(c); return }
            try { (c.getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ID, notificacao(c)) } catch (e: Throwable) {}
        }

        private fun notificacao(c: Context): Notification {
            val nm = c.getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CANAL) == null)
                nm.createNotificationChannel(NotificationChannel(CANAL, "Downloads de filmes", NotificationManager.IMPORTANCE_LOW))
            val ativos = Baixados.lista.filter { it.ativo }
            val a = ativos.firstOrNull { it.estado == "baixando" || it.estado == "convertendo" } ?: ativos.firstOrNull()
            val titulo = when { a == null -> "Downloads"; a.estado == "convertendo" -> "Convertendo para 4K: ${a.titulo}"; a.estado == "na fila" -> "Na fila: ${a.titulo}"; else -> "Baixando: ${a.titulo}" }
            val texto = buildString {
                if (a != null) {
                    append("${a.progresso}%"); if (a.resta.isNotBlank()) append(" · ${a.resta}")
                    if (a.estado == "baixando" && a.total > 0) append(" · ${Baixados.gb(a.feito)} de ${Baixados.gb(a.total)}")
                    if (a.estado == "baixando" && a.velocidade > 0) append(" · ${"%.1f".format(a.velocidade / 1e6).replace('.', ',')} MB/s")
                    if (a.aviso.isNotBlank()) append(" · ${a.aviso}")
                }
                if (ativos.size > 1) append(" · +${ativos.size - 1} na fila")
            }
            val abrir = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val b = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CANAL) else @Suppress("DEPRECATION") Notification.Builder(c))
                .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(titulo).setContentText(texto)
                .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(abrir)
                .setProgress(100, a?.progresso ?: 0, a == null || (a.estado == "baixando" && a.total <= 0))
            if (a != null) {
                val cancelar = PendingIntent.getService(c, a.id.hashCode(), Intent(c, BaixarServico::class.java).setAction(CANCELAR).putExtra("id", a.id),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                @Suppress("DEPRECATION") b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", cancelar)
            }
            return b.build()
        }
    }
}
