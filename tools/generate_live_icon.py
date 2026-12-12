import pathlib, sys, zipfile, struct
archive, output = map(pathlib.Path, sys.argv[1:])
drawable = output / "drawable-nodpi"
layout = output / "layout"
drawable.mkdir(parents=True, exist_ok=True)
layout.mkdir(parents=True, exist_ok=True)
shapes = output / "drawable"
shapes.mkdir(parents=True, exist_ok=True)
(shapes / "scm_live_label.xml").write_text('<shape xmlns:android="http://schemas.android.com/apk/res/android"><solid android:color="#E6092018"/><corners android:radius="8dp"/><stroke android:width="1dp" android:color="#A6C6A344"/></shape>', encoding="utf-8")
with zipfile.ZipFile(archive) as z:
    names = {pathlib.PurePosixPath(n).name: n for n in z.namelist() if n.endswith(".webp")}
    for i in range(1, 101):
        name = f"live_icon_{i-1}.webp"
        data = z.read(names[name])
        assert data[:4] == b"RIFF" and data[8:12] == b"WEBP", name
        (drawable / f"scm_live_{i:03}.webp").write_bytes(data)
(shapes / "scm_live_badge.xml").write_text('<shape xmlns:android="http://schemas.android.com/apk/res/android"><solid android:color="#D32F2F"/><corners android:radius="20dp"/></shape>', encoding="utf-8")
frames = "\n".join(f'<ImageView android:layout_width="match_parent" android:layout_height="match_parent" android:scaleType="fitCenter" android:src="@drawable/scm_live_{i:03}" android:importantForAccessibility="no"/>' for i in range(1, 101))
(layout / "scm_live_icon.xml").write_text('''<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
 android:id="@+id/live_icon_root" android:layout_width="match_parent" android:layout_height="match_parent"
 android:orientation="vertical" android:gravity="center" android:padding="0dp">
 <FrameLayout android:layout_width="match_parent" android:layout_height="0dp" android:layout_weight="1">
 <ViewFlipper android:id="@+id/live_icon_flipper" android:layout_width="match_parent" android:layout_height="match_parent"
 android:autoStart="true" android:flipInterval="100">
 ''' + frames + '''
 </ViewFlipper>
 <TextView android:id="@+id/live_icon_badge" android:layout_width="wrap_content" android:layout_height="wrap_content" android:layout_gravity="top|end" android:layout_marginEnd="5dp" android:layout_marginTop="3dp" android:minWidth="22dp" android:minHeight="22dp" android:gravity="center" android:paddingStart="4dp" android:paddingEnd="4dp" android:includeFontPadding="false" android:textColor="#FFFFFF" android:textSize="12sp" android:textStyle="bold" android:background="@drawable/scm_live_badge" android:visibility="gone"/>
 </FrameLayout>
 <TextView android:id="@+id/live_icon_caption" android:layout_width="match_parent" android:layout_height="24dp" android:layout_gravity="center_horizontal" android:gravity="center"
 android:text="SCM Party" android:contentDescription="SCM Party" android:textColor="#FFF1CE" android:textSize="11sp" android:fontFamily="sans-serif-medium" android:maxLines="2" android:ellipsize="none" android:includeFontPadding="false" android:autoSizeTextType="uniform" android:autoSizeMinTextSize="7sp" android:autoSizeMaxTextSize="11sp" android:autoSizeStepGranularity="1sp" android:background="@drawable/scm_live_label" android:paddingStart="2dp" android:paddingEnd="2dp" android:paddingTop="1dp" android:paddingBottom="1dp"
 android:shadowColor="#FF000000" android:shadowRadius="2" android:shadowDy="1"/>
</LinearLayout>''', encoding="utf-8")
