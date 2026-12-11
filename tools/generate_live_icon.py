import pathlib, sys, zipfile, struct
archive, output = map(pathlib.Path, sys.argv[1:])
drawable = output / "drawable-nodpi"
layout = output / "layout"
drawable.mkdir(parents=True, exist_ok=True)
layout.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(archive) as z:
    names = {pathlib.PurePosixPath(n).name: n for n in z.namelist() if n.endswith(".png")}
    for i in range(1, 101):
        name = f"frame_{i:03}.png"
        data = z.read(names[name])
        assert data[:8] == b"\x89PNG\r\n\x1a\n" and struct.unpack(">II", data[16:24]) == (256, 256), name
        (drawable / f"scm_live_{i:03}.png").write_bytes(data)
frames = "\n".join(f'<ImageView android:layout_width="match_parent" android:layout_height="match_parent" android:scaleType="fitCenter" android:src="@drawable/scm_live_{i:03}" android:importantForAccessibility="no"/>' for i in range(1, 101))
(layout / "scm_live_icon.xml").write_text('''<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
 android:id="@+id/live_icon_root" android:layout_width="match_parent" android:layout_height="match_parent"
 android:orientation="vertical" android:gravity="center" android:padding="0dp">
 <ViewFlipper android:id="@+id/live_icon_flipper" android:layout_width="match_parent" android:layout_height="0dp"
 android:layout_weight="1" android:autoStart="true" android:flipInterval="100">
 ''' + frames + '''
 </ViewFlipper>
 <TextView android:layout_width="match_parent" android:layout_height="wrap_content" android:gravity="center"
 android:text="SCM Party" android:textColor="#FFFFFF" android:textSize="11sp" android:singleLine="true"
 android:shadowColor="#AA000000" android:shadowRadius="2" android:shadowDy="1"/>
</LinearLayout>''', encoding="utf-8")
