package com.campus.wifilogin

val State.title get() = when (this) {
    State.NO_WIFI -> R.string.no_wifi
    State.CHECKING -> R.string.checking
    State.ONLINE -> R.string.online
    State.NEEDS_LOGIN -> R.string.needs_login
    State.REJECTED -> R.string.rejected
    State.STOPPED -> R.string.stopped
    State.UNTRUSTED -> R.string.untrusted
    State.OTHER_PORTAL -> R.string.other_portal
    State.NO_INTERNET -> R.string.no_internet
}

val State.detail get() = when (this) {
    State.NO_WIFI -> R.string.no_wifi_detail
    State.CHECKING -> R.string.checking_detail
    State.ONLINE -> R.string.online_detail
    State.NEEDS_LOGIN -> R.string.needs_login_detail
    State.REJECTED -> R.string.rejected_detail
    State.STOPPED -> R.string.stopped_detail
    State.UNTRUSTED -> R.string.untrusted_detail
    State.OTHER_PORTAL -> R.string.other_portal_detail
    State.NO_INTERNET -> R.string.no_internet_detail
}
