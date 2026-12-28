"""Makes one variant of the app in this copy, to see what an install check says about it."""
import sys
v=sys.argv[1]; m='app/src/main/AndroidManifest.xml'; u='app/src/main/kotlin/app/goaltracker/planner/Updater.kt'
s=open(m).read(); P='    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />\n'
assert s.count(P)==1
if v in ('none','usage'): s=s.replace(P,'')
if v=='usage': s=s.replace('    <uses-permission android:name="android.permission.INTERNET" />\n','    <uses-permission android:name="android.permission.INTERNET" />\n    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" />\n')
if v=='view':
    s=s.replace('        <receiver android:name=".InstallReceiver" android:exported="false" />\n','        <provider android:name=".UpdateFile" android:authorities="${applicationId}.updates" android:exported="false" android:grantUriPermissions="true" />\n')
    t=open(u).read(); a=t.index('    private fun startInstaller('); b=t.index('    /** What changed, once,')
    t=t[:a]+'''    private fun startInstaller(c: Context, f: File) {
        c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse("content://${c.packageName}.updates/${f.name}"), "application/vnd.android.package-archive").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

'''+t[b:]
    a=t.index('class InstallReceiver'); t=t[:a]+'''class UpdateFile : android.content.ContentProvider() {
    override fun onCreate() = true
    override fun getType(uri: android.net.Uri) = "application/vnd.android.package-archive"
    override fun openFile(uri: android.net.Uri, mode: String): android.os.ParcelFileDescriptor = android.os.ParcelFileDescriptor.open(File(File(context!!.cacheDir, "updates"), File(uri.path!!).name), android.os.ParcelFileDescriptor.MODE_READ_ONLY)
    override fun query(uri: android.net.Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun insert(uri: android.net.Uri, v: android.content.ContentValues?) = null
    override fun delete(uri: android.net.Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: android.net.Uri, v: android.content.ContentValues?, s: String?, a: Array<String>?) = 0
}
'''
    for i in ('PendingIntent','content.BroadcastReceiver','content.pm.PackageInstaller'):
        l='import android.'+('app.' if i=='PendingIntent' else '')+i+'\n'; assert l in t,l; t=t.replace(l,'')
    open(u,'w').write(t)
open(m,'w').write(s)
