package com.example.djirc2joysender

import android.app.Application

/**
 * 应用入口（AndroidManifest 的 android:name=".Rc2App"）。
 *
 * v0.1.3 起已移除大疆 MSDK（含 SecNeo 加固壳），启动不再加载任何大疆 SDK，
 * 只负责正常渲染界面；摇杆改由 Rc331Input 连接本机 127.0.0.1:40007 读取。
 */
class Rc2App : Application()