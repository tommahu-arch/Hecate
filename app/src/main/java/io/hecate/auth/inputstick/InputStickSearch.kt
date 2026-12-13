package io.hecate.auth.inputstick

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import io.hecate.auth.utils.getParcelableExtraCompat

/** Looks for the Bluetooth devices around, of both kinds. The caller holds the permissions. */
@SuppressLint("MissingPermission")
@RequiresApi(Build.VERSION_CODES.S)
class InputStickSearch(
    private val context: Context,
    private val adapter: BluetoothAdapter,
    private val onFound: (name: String, address: String, lowEnergy: Boolean) -> Unit
) {
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            intent.getParcelableExtraCompat<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)?.let { found(it) }
        }
    }

    private val lowEnergyCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = found(result.device)
    }

    private fun found(device: BluetoothDevice) {
        val name = device.name ?: return
        onFound(name, device.address, device.type == BluetoothDevice.DEVICE_TYPE_LE)
    }

    fun start() {
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothDevice.ACTION_FOUND), ContextCompat.RECEIVER_EXPORTED
        )
        adapter.startDiscovery()
        adapter.bluetoothLeScanner?.startScan(lowEnergyCallback)
    }

    fun stop() {
        context.unregisterReceiver(receiver)
        adapter.cancelDiscovery()
        adapter.bluetoothLeScanner?.stopScan(lowEnergyCallback)
    }
}
