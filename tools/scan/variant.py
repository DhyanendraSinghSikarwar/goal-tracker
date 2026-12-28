"""Makes one variant of the app in this copy, to see what an install check says about it."""
import sys
v=sys.argv[1]; m='app/src/main/AndroidManifest.xml'; s=open(m).read(); assert '"android.permission.REQUEST_INSTALL_PACKAGES"' not in s
I='    <uses-permission android:name="android.permission.INTERNET" />\n'; assert I in s
if v=='usage': s=s.replace(I,I+'    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" />\n')
if v=='control': s=s.replace(I,I+'    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />\n')
open(m,'w').write(s)
