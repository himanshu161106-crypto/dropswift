package app.dropswift

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import java.util.Collections
import java.util.UUID

/**
 * Bluetooth "radar": find nearby DropSwift senders without a QR.
 * Bluetooth only carries the introduction (name + the same text the QR holds), never the files.
 * The sender must tap Allow before a phone gets the link details.
 */
@SuppressLint("MissingPermission")
object Radar {
    val SERVICE: UUID = UUID.fromString("6d2f0001-5d1e-4b8a-9a3e-44535735a001")
    private val ASK: UUID = UUID.fromString("6d2f0002-5d1e-4b8a-9a3e-44535735a001")
    private val LINK: UUID = UUID.fromString("6d2f0003-5d1e-4b8a-9a3e-44535735a001")
    private const val MAKER = 0xFFFF

    private val main = Handler(Looper.getMainLooper())

    fun permissions(): Array<String> = if (Build.VERSION.SDK_INT >= 31) arrayOf(
        android.Manifest.permission.BLUETOOTH_SCAN,
        android.Manifest.permission.BLUETOOTH_ADVERTISE,
        android.Manifest.permission.BLUETOOTH_CONNECT
    ) else arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasPermissions(ctx: Context) = permissions().all { ctx.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED }

    private fun adapter(ctx: Context): BluetoothAdapter? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun isOn(ctx: Context) = try {
        adapter(ctx)?.isEnabled == true
    } catch (_: Throwable) {
        false
    }

    // ------------------------------------------------------------- sender

    private var server: BluetoothGattServer? = null
    private var advertiser: AdvertiseCallback? = null
    @Volatile private var linkText = ""
    private val allowed = Collections.synchronizedSet(HashSet<String>())
    private val asked = Collections.synchronizedSet(HashSet<String>())

    /**
     * Start announcing this sender. [askAllow] is called on the main thread with the asking phone's
     * name; call the given function with true to allow.
     */
    fun startSender(ctx: Context, name: String, link: String, log: (String) -> Unit, askAllow: (String, (Boolean) -> Unit) -> Unit): Boolean {
        stopSender(ctx)
        if (!hasPermissions(ctx) || !isOn(ctx)) return false
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val ad = bm.adapter ?: return false
        val leAdv = ad.bluetoothLeAdvertiser ?: return false
        linkText = link
        allowed.clear()
        asked.clear()
        try {
            lateinit var gs: BluetoothGattServer
            gs = bm.openGattServer(ctx, object : BluetoothGattServerCallback() {
                override fun onCharacteristicWriteRequest(
                    device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
                    preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray?
                ) {
                    if (responseNeeded) {
                        try {
                            gs.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, 0, null)
                        } catch (_: Throwable) {
                        }
                    }
                    if (characteristic.uuid != ASK) return
                    val who = String(value ?: ByteArray(0), Charsets.UTF_8).take(40).ifEmpty { "Ek phone" }
                    val addr = device.address
                    if (!asked.add(addr)) return
                    log("radar: $who asks to join")
                    main.post { askAllow(who) { ok -> if (ok) allowed.add(addr) } }
                }

                override fun onCharacteristicReadRequest(device: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic) {
                    val full = if (characteristic.uuid == LINK && allowed.contains(device.address)) linkText.toByteArray(Charsets.UTF_8) else ByteArray(0)
                    val part = if (offset >= full.size) ByteArray(0) else full.copyOfRange(offset, full.size)
                    try {
                        gs.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, part)
                    } catch (_: Throwable) {
                    }
                }
            })
            val svc = BluetoothGattService(SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
            svc.addCharacteristic(BluetoothGattCharacteristic(ASK, BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE))
            svc.addCharacteristic(BluetoothGattCharacteristic(LINK, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ))
            gs.addService(svc)
            server = gs

            val settings = AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
                .setConnectable(true)
                .build()
            val data = AdvertiseData.Builder().addServiceUuid(ParcelUuid(SERVICE)).setIncludeDeviceName(false).build()
            var short = name
            while (short.isNotEmpty() && short.toByteArray(Charsets.UTF_8).size > 24) short = short.dropLast(1)
            val nameBytes = short.toByteArray(Charsets.UTF_8)
            val scan = AdvertiseData.Builder().addManufacturerData(MAKER, nameBytes).setIncludeDeviceName(false).build()
            val cb = object : AdvertiseCallback() {
                override fun onStartFailure(errorCode: Int) {
                    log("radar: advertise failed $errorCode")
                }

                override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                    log("radar: announcing as $name")
                }
            }
            leAdv.startAdvertising(settings, data, scan, cb)
            advertiser = cb
            return true
        } catch (e: Throwable) {
            log("radar: sender failed ${e.message}")
            stopSender(ctx)
            return false
        }
    }

    /** The QR text changed (e.g. Wi-Fi link moved to another band). */
    fun updateLink(link: String) {
        linkText = link
    }

    fun stopSender(ctx: Context) {
        try {
            val cb = advertiser
            if (cb != null) adapter(ctx)?.bluetoothLeAdvertiser?.stopAdvertising(cb)
        } catch (_: Throwable) {
        }
        advertiser = null
        try {
            server?.close()
        } catch (_: Throwable) {
        }
        server = null
        allowed.clear()
        asked.clear()
    }

    // ------------------------------------------------------------- receiver

    class Found(val device: BluetoothDevice, val name: String, var rssi: Int)

    private var scanCb: ScanCallback? = null

    fun startScan(ctx: Context, onUpdate: (List<Found>) -> Unit, log: (String) -> Unit): Boolean {
        stopScan(ctx)
        if (!hasPermissions(ctx) || !isOn(ctx)) return false
        val scanner = adapter(ctx)?.bluetoothLeScanner ?: return false
        val found = LinkedHashMap<String, Found>()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val bytes = result.scanRecord?.getManufacturerSpecificData(MAKER)
                val name = if (bytes != null) String(bytes, Charsets.UTF_8) else "DropSwift"
                val key = result.device.address
                val f = found[key]
                if (f == null) found[key] = Found(result.device, name, result.rssi) else f.rssi = result.rssi
                main.post { onUpdate(found.values.sortedByDescending { it.rssi }) }
            }

            override fun onScanFailed(errorCode: Int) {
                log("radar: scan failed $errorCode")
            }
        }
        return try {
            scanner.startScan(
                listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()),
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                cb
            )
            scanCb = cb
            true
        } catch (e: Throwable) {
            log("radar: scan error ${e.message}")
            false
        }
    }

    fun stopScan(ctx: Context) {
        val cb = scanCb ?: return
        scanCb = null
        try {
            adapter(ctx)?.bluetoothLeScanner?.stopScan(cb)
        } catch (_: Throwable) {
        }
    }

    private var asking: BluetoothGatt? = null

    /**
     * Ask a sender for its link details. [done] gets the QR text, or null if refused / timed out.
     * Waits up to 60 s for the sender to tap Allow.
     */
    fun ask(ctx: Context, f: Found, myName: String, log: (String) -> Unit, done: (String?) -> Unit) {
        cancelAsk()
        val until = System.currentTimeMillis() + 60_000
        var finished = false
        fun finish(v: String?) {
            if (finished) return
            finished = true
            main.post { done(v) }
            cancelAsk()
        }
        try {
            val g = f.device.connectGatt(ctx, false, object : BluetoothGattCallback() {
                var askChar: BluetoothGattCharacteristic? = null
                var linkChar: BluetoothGattCharacteristic? = null

                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        log("radar: connected to ${f.name}")
                        if (!gatt.requestMtu(247)) gatt.discoverServices()
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        finish(null)
                    }
                }

                override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                    gatt.discoverServices()
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    val s = gatt.getService(SERVICE)
                    askChar = s?.getCharacteristic(ASK)
                    linkChar = s?.getCharacteristic(LINK)
                    val a = askChar
                    if (a == null || linkChar == null) {
                        finish(null)
                        return
                    }
                    @Suppress("DEPRECATION")
                    a.value = myName.toByteArray(Charsets.UTF_8).let { if (it.size > 40) it.copyOf(40) else it }
                    a.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    @Suppress("DEPRECATION")
                    gatt.writeCharacteristic(a)
                }

                override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                    main.postDelayed({ poll(gatt) }, 800)
                }

                fun poll(gatt: BluetoothGatt) {
                    if (finished) return
                    if (System.currentTimeMillis() > until) {
                        finish(null)
                        return
                    }
                    try {
                        @Suppress("DEPRECATION")
                        if (!gatt.readCharacteristic(linkChar)) main.postDelayed({ poll(gatt) }, 1500)
                    } catch (_: Throwable) {
                        finish(null)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                    @Suppress("DEPRECATION")
                    val v = characteristic.value
                    if (v != null && v.isNotEmpty()) finish(String(v, Charsets.UTF_8))
                    else main.postDelayed({ poll(gatt) }, 1500)
                }
            }, BluetoothDevice.TRANSPORT_LE)
            asking = g
        } catch (e: Throwable) {
            log("radar: ask failed ${e.message}")
            finish(null)
        }
    }

    fun cancelAsk() {
        val g = asking ?: return
        asking = null
        try {
            g.disconnect()
            g.close()
        } catch (_: Throwable) {
        }
    }
}
