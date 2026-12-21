package com.anyfilm.app.data.network

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.SystemConfiguration.SCNetworkReachabilityCreateWithName
import platform.SystemConfiguration.SCNetworkReachabilityGetFlags
import platform.SystemConfiguration.kSCNetworkReachabilityFlagsIsWWAN

@OptIn(ExperimentalForeignApi::class)
actual fun isCellularNetwork(): Boolean = memScoped {
    val reachability = SCNetworkReachabilityCreateWithName(null, "movieboxhd.net") ?: return false
    val flags = alloc<UIntVar>()
    if (!SCNetworkReachabilityGetFlags(reachability, flags.ptr)) return false
    (flags.value and kSCNetworkReachabilityFlagsIsWWAN) != 0u
}
