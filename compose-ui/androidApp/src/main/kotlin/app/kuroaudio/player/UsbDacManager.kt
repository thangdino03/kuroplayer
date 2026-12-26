package app.kuroaudio.player

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import app.kuroaudio.player.bridge.KuroEngine

/**
 * Manages USB-C DAC detection, permission requests, and direct USB Host descriptor handoff
 * to Rust `audio-core` so PCM streams bypass Android's AudioFlinger mixer.
 */
class UsbDacManager(private val context: Context) {

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private var activeConnection: UsbDeviceConnection? = null
    private var activeInterface: UsbInterface? = null
    private var registered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = intent.usbDeviceExtra() ?: return
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (granted) {
                        openAndRegisterDac(device)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = intent.usbDeviceExtra() ?: return
                    if (isAudioDevice(device)) {
                        requestOrOpen(device)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    releaseDac()
                }
            }
        }
    }

    fun start() {
        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(ACTION_USB_PERMISSION)
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(usbReceiver, filter)
            }
            registered = true
        }

        usbManager.deviceList.values.firstOrNull { isAudioDevice(it) }?.let { requestOrOpen(it) }
    }

    fun stop() {
        if (registered) {
            runCatching { context.unregisterReceiver(usbReceiver) }
            registered = false
        }
        releaseDac()
    }

    private fun requestOrOpen(device: UsbDevice) {
        if (usbManager.hasPermission(device)) {
            openAndRegisterDac(device)
        } else {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
                flags,
            )
            usbManager.requestPermission(device, pendingIntent)
        }
    }

    private fun openAndRegisterDac(device: UsbDevice) {
        releaseDac()
        val target = findAudioOutEndpoint(device) ?: return
        val (intf, endpoint) = target
        val conn = usbManager.openDevice(device) ?: return
        if (!conn.claimInterface(intf, true)) {
            conn.close()
            return
        }
        activeConnection = conn
        activeInterface = intf
        KuroEngine.setAndroidUsbDac(
            fd = conn.fileDescriptor,
            endpointOut = endpoint.address,
            maxPacketSize = endpoint.maxPacketSize,
            deviceName = device.productName ?: "USB DAC",
            sampleRateHz = 96_000,
            bitDepth = 24,
        )
    }

    private fun releaseDac() {
        activeInterface?.let { intf ->
            runCatching { activeConnection?.releaseInterface(intf) }
        }
        runCatching { activeConnection?.close() }
        activeInterface = null
        activeConnection = null
        KuroEngine.clearAndroidUsbDac()
    }

    private fun isAudioDevice(device: UsbDevice): Boolean {
        if (device.deviceClass == UsbConstants.USB_CLASS_AUDIO) return true
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                return true
            }
        }
        return false
    }

    private fun findAudioOutEndpoint(device: UsbDevice): Pair<UsbInterface, UsbEndpoint>? {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass != UsbConstants.USB_CLASS_AUDIO) continue
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                if (ep.direction == UsbConstants.USB_DIR_OUT) {
                    return intf to ep
                }
            }
        }
        return null
    }

    private fun Intent.usbDeviceExtra(): UsbDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }

    companion object {
        private const val ACTION_USB_PERMISSION = "app.kuroaudio.player.USB_PERMISSION"
    }
}
