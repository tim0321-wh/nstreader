package com.nookreader.app;

import android.util.Log;
import android.view.View;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

public final class EpdHelper {

    private static final String TAG = "EpdHelper";
    private static boolean initialized = false;
    private static boolean supported = false;

    private static Object controllerInstance;
    private static Method setRegionMethod;
    private static Constructor<?> regionParamsCtor;
    private static Object regionApp3;
    private static Object waveGU;
    private static Object waveGC;
    private static Object waveDU;
    private static Object modeOneshotAll;

    private static synchronized void init() {
        if (initialized) return;
        initialized = true;
        try {
            Class<?> epdClass = Class.forName("android.hardware.EpdController");
            Class<?> regionEnum = Class.forName("android.hardware.EpdController$Region");
            Class<?> waveEnum = Class.forName("android.hardware.EpdController$Wave");
            Class<?> modeEnum = Class.forName("android.hardware.EpdController$Mode");

            Class<?> paramsClass;
            try {
                paramsClass = Class.forName("android.hardware.EpdRegionParams");
            } catch (ClassNotFoundException e) {
                paramsClass = Class.forName("android.hardware.EpdController$RegionParams");
            }

            regionApp3 = findEnumConstant(regionEnum, "APP_3");
            waveGU = findEnumConstant(waveEnum, "GU");
            if (waveGU == null) waveGU = findEnumConstant(waveEnum, "GL16");
            waveGC = findEnumConstant(waveEnum, "GC");
            waveDU = findEnumConstant(waveEnum, "DU");
            modeOneshotAll = findEnumConstant(modeEnum, "ONESHOT_ALL");
            if (modeOneshotAll == null) modeOneshotAll = findEnumConstant(modeEnum, "ONESHOT");

            for (Constructor<?> c : paramsClass.getConstructors()) {
                Class<?>[] pt = c.getParameterTypes();
                if (pt.length == 5
                        && pt[0] == int.class && pt[1] == int.class
                        && pt[2] == int.class && pt[3] == int.class
                        && pt[4].isAssignableFrom(waveEnum)) {
                    regionParamsCtor = c;
                    break;
                }
            }

            for (Method m : epdClass.getMethods()) {
                if (!m.getName().equals("setRegion")) continue;
                Class<?>[] pt = m.getParameterTypes();
                if (pt.length == 4
                        && pt[0] == String.class
                        && pt[1] == regionEnum
                        && pt[2] == paramsClass
                        && pt[3] == modeEnum) {
                    setRegionMethod = m;
                    break;
                } else if (pt.length == 3
                        && pt[0] == String.class
                        && pt[1] == regionEnum
                        && pt[2] == paramsClass
                        && setRegionMethod == null) {
                    setRegionMethod = m;
                }
            }

            if (setRegionMethod != null && regionParamsCtor != null && regionApp3 != null) {
                if (!Modifier.isStatic(setRegionMethod.getModifiers())) {
                    controllerInstance = epdClass.newInstance();
                }
                supported = true;
                Log.i(TAG, "Nook EPD controller enabled: " + paramsClass.getName());
            }
        } catch (Throwable t) {
            Log.d(TAG, "EPD controller unavailable: " + t.getMessage());
            supported = false;
        }
    }

    private static Object findEnumConstant(Class<?> enumClass, String name) {
        Object[] constants = enumClass.getEnumConstants();
        if (constants == null) return null;
        for (int i = 0; i < constants.length; i++) {
            if (name.equals(((Enum<?>) constants[i]).name())) {
                return constants[i];
            }
        }
        return constants.length > 0 ? constants[0] : null;
    }

    public static void requestRefresh(View view, boolean fullClean, boolean fastDu) {
        init();
        if (view != null) {
            view.invalidate();
        }
        if (!supported || view == null) return;
        try {
            Object wave = fullClean ? waveGC : (fastDu ? waveDU : waveGU);
            if (wave == null) wave = waveGU;
            int w = view.getWidth() > 0 ? view.getWidth() : 600;
            int h = view.getHeight() > 0 ? view.getHeight() : 800;
            Object params = regionParamsCtor.newInstance(
                    Integer.valueOf(0), Integer.valueOf(0),
                    Integer.valueOf(w), Integer.valueOf(h), wave);
            if (setRegionMethod.getParameterTypes().length == 4) {
                setRegionMethod.invoke(controllerInstance, "NookReader", regionApp3, params, modeOneshotAll);
            } else {
                setRegionMethod.invoke(controllerInstance, "NookReader", regionApp3, params);
            }
        } catch (Throwable t) {
            Log.d(TAG, "EPD refresh failed: " + t.getMessage());
        }
    }
}
