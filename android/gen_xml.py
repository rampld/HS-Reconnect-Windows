import os
c = chr(58)
os.makedirs("app/src/main/res/layout", exist_ok=True)
os.makedirs("app/src/main/res/xml", exist_ok=True)

def fix(s):
    s = s.replace("XNS", f"xmlns{c}android")
    s = s.replace("XTOOLS", f"xmlns{c}tools")
    s = s.replace("XHTTP", f"http{c}")
    s = s.replace("XA", f"android{c}")
    s = s.replace("XT", f"tools{c}")
    s = s.replace("XRES", f"@android{c}")
    return s.lstrip()

w_layout = """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout XNS="XHTTP//://android.com"
    XAid="@+id/widget_root"
    XAlayout_width="match_parent"
    XAlayout_height="match_parent"
    XAorientation="vertical"
    XAgravity="center"
    XAbackground="#1E1E1E"
    XApadding="8dp">
    <TextView
        XAlayout_width="wrap_content"
        XAlayout_height="wrap_content"
        XAtext="HS Reconnect"
        XAtextColor="#F5E6C8"
        XAtextSize="13sp"
        XAtextStyle="bold" />
    <TextView
        XAid="@+id/widget_status"
        XAlayout_width="wrap_content"
        XAlayout_height="wrap_content"
        XAtext="OFF"
        XAtextColor="#9E9E9E"
        XAtextSize="12sp"
        XAtextStyle="bold"
        XApaddingTop="2dp" />
</LinearLayout>"""
open("app/src/main/res/layout/widget_hs.xml", "w").write(fix(w_layout))

w_info = """<?xml version="1.0" encoding="utf-8"?>
<appwidget-provider XNS="XHTTP//://android.com"
    XAminWidth="110dp"
    XAminHeight="40dp"
    XAupdatePeriodMillis="0"
    XAinitialLayout="@layout/widget_hs"
    XAresizeMode="horizontal|vertical" />"""
open("app/src/main/res/xml/hs_widget_info.xml", "w").write(fix(w_info))

manifest = """<?xml version="1.0" encoding="utf-8"?>
<manifest XNS="XHTTP//://android.com" XTOOLS="XHTTP//://android.com">
    <uses-permission XAname="android.permission.INTERNET" />
    <uses-permission XAname="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission XAname="android.permission.FOREGROUND_SERVICE" />
    <uses-permission XAname="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission XAname="android.permission.POST_NOTIFICATIONS" />
    <uses-permission XAname="android.permission.REQUEST_INSTALL_PACKAGES" />
    <uses-permission XAname="android.permission.RECEIVE_BOOT_COMPLETED" />
    <uses-permission XAname="android.permission.PACKAGE_USAGE_STATS" XTignore="ProtectedPermissions" />
    <application XAlabel="HS Reconnect" XAtheme="XRESstyle/Theme.Material.NoActionBar">
        <activity XAname=".MainActivity" XAexported="true">
            <intent-filter>
                <action XAname="android.intent.action.MAIN" />
                <category XAname="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        <service XAname=".OverlayService" XAexported="false" XAforegroundServiceType="specialUse">
            <property XAname="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" XAvalue="Game floating overlay button" />
        </service>
        <service XAname=".ReconnectVpnService" XAexported="false" XApermission="android.permission.BIND_VPN_SERVICE">
            <intent-filter>
                <action XAname="android.net.VpnService" />
            </intent-filter>
        </service>
        <service XAname=".HsTileService" XAlabel="HS Reconnect" XAicon="XRESdrawable/ic_popup_sync" XApermission="android.permission.BIND_QUICK_SETTINGS_TILE" XAexported="true">
            <intent-filter>
                <action XAname="android.service.quicksettings.action.QS_TILE" />
            </intent-filter>
        </service>
        <receiver XAname=".BootReceiver" XAexported="true">
            <intent-filter>
                <action XAname="android.intent.action.BOOT_COMPLETED" />
            </intent-filter>
        </receiver>
        <receiver XAname=".HsAppWidget" XAlabel="HS Reconnect" XAexported="true">
            <intent-filter>
                <action XAname="android.appwidget.action.APPWIDGET_UPDATE" />
            </intent-filter>
            <meta-data XAname="android.appwidget.provider" XAresource="@xml/hs_widget_info" />
        </receiver>
    </application>
</manifest>"""
open("app/src/main/AndroidManifest.xml", "w").write(fix(manifest))
