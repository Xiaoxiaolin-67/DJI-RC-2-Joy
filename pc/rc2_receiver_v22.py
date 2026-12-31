# -*- coding: utf-8 -*-
"""
大疆 RC2 摇杆 + 波轮 + 按键 -> vJoy 虚拟手柄（接收端 v2.2，配套 App 2.2）

App 同一端口发三种包（UDP，UTF-8 文本）：
    摇杆包：  lx,ly,rx,ry           -1.000 ~ 1.000      50 次/秒
    波轮包：  W,wl,wr               -1.000 ~ 1.000      变化时发送
    按键包：  B,mask                位图：1=C1 2=C2 4=半按拍照 8=全按拍照
                                        16=录像 32=返航 64=CNS

映射：
    摇杆 -> vJoy X / Y / RX / RY
    波轮 -> vJoy Slider0 / Slider1（需要在 Configure vJoy 里把滑块数量设成 2）
    按键 -> vJoy Button 1 ~ 7

用法：
    python rc2_receiver_v22.py
    python rc2_receiver_v22.py --dump        # 不装 vJoy 也能先看数据
"""

import argparse
import socket
import sys
import time

MID = 16384
MAXV = 32767

BTN_NAMES = ["C1", "C2", "半按拍照", "全按拍照", "录像", "返航", "CNS"]


def to_vjoy(value, deadzone=0.02):
    v = max(-1.0, min(1.0, value))
    if abs(v) < deadzone:
        v = 0.0
    return int(MID + v * (MAXV - MID))


def load_vjoy():
    try:
        import pyvjoy
        return pyvjoy
    except ImportError:
        print("缺少 pyvjoy，请先执行：pip install pyvjoy")
        print("只想验证数据有没有过来，可以加 --dump 参数运行。")
        return None


def btn_text(mask):
    if mask == 0:
        return "-"
    return "+".join(BTN_NAMES[i] for i in range(len(BTN_NAMES)) if (mask >> i) & 1)


def main():
    parser = argparse.ArgumentParser(description="RC2 摇杆+波轮+按键 UDP 接收 -> vJoy")
    parser.add_argument("--port", type=int, default=8080)
    parser.add_argument("--device", type=int, default=1)
    parser.add_argument("--invert-y", action="store_true")
    parser.add_argument("--dump", action="store_true", help="只打印，不写 vJoy")
    parser.add_argument("--quiet", action="store_true")
    args = parser.parse_args()

    joy = None
    pyvjoy = None
    if not args.dump:
        pyvjoy = load_vjoy()
        if pyvjoy is None:
            return
        try:
            joy = pyvjoy.VJoyDevice(args.device)
        except Exception as e:
            print("初始化 vJoy 失败：%s" % e)
            print("请先打开 Configure vJoy，勾选 Enable vJoy 并点 Apply")
            return

    slider0 = getattr(pyvjoy, "HID_USAGE_SLIDER0", 0x36) if pyvjoy else 0x36
    slider1 = getattr(pyvjoy, "HID_USAGE_SLIDER1", 0x37) if pyvjoy else 0x37

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        sock.bind(("0.0.0.0", args.port))
    except OSError as e:
        print("端口 %d 绑定失败：%s" % (args.port, e))
        return

    print("=" * 66)
    if args.dump:
        print("DUMP 模式：UDP 0.0.0.0:%d（只打印，不写 vJoy）" % args.port)
    else:
        print("UDP 0.0.0.0:%d  ->  vJoy Device %d" % (args.port, args.device))
    print("等遥控器发数据…… Ctrl+C 退出")
    print("=" * 66)

    sock.settimeout(1.0)
    count = 0
    last_addr = None
    last_print = 0.0
    last_line = None
    btn_mask = 0
    last_btn_mask = -1
    wl = wr = 0.0

    try:
        while True:
            try:
                data, addr = sock.recvfrom(1024)
            except socket.timeout:
                continue

            text = data.decode("utf-8", "ignore").strip()
            parts = text.split(",")

            # 按键包
            if len(parts) == 2 and parts[0] == "B":
                try:
                    mask = int(parts[1])
                except ValueError:
                    continue
                btn_mask = mask
                if joy is not None and mask != last_btn_mask:
                    for i in range(len(BTN_NAMES)):
                        joy.set_button(i + 1, 1 if (mask >> i) & 1 else 0)
                    last_btn_mask = mask
                if args.dump and mask != last_btn_mask:
                    last_btn_mask = mask
                    print("按键：%s（mask=%d）" % (btn_text(mask), mask))
                continue

            # 波轮包
            if len(parts) == 3 and parts[0] == "W":
                try:
                    wl, wr = float(parts[1]), float(parts[2])
                except ValueError:
                    continue
                if joy is not None:
                    joy.set_axis(slider0, to_vjoy(wl, 0.01))
                    joy.set_axis(slider1, to_vjoy(wr, 0.01))
                if args.dump:
                    print("波轮：左 %+.2f  右 %+.2f" % (wl, wr))
                continue

            # 摇杆包
            if len(parts) != 4:
                continue
            try:
                lx, ly, rx, ry = (float(p) for p in parts)
            except ValueError:
                continue

            if args.invert_y:
                ly = -ly
                ry = -ry

            if joy is not None:
                joy.set_axis(pyvjoy.HID_USAGE_X, to_vjoy(lx))
                joy.set_axis(pyvjoy.HID_USAGE_Y, to_vjoy(ly))
                joy.set_axis(pyvjoy.HID_USAGE_RX, to_vjoy(rx))
                joy.set_axis(pyvjoy.HID_USAGE_RY, to_vjoy(ry))

            count += 1
            if addr != last_addr:
                last_addr = addr
                print("收到来自 %s:%d 的数据" % addr)

            now = time.time()
            line = ("包 %-7d | X %+.2f Y %+.2f RX %+.2f RY %+.2f | 波轮 %+.2f,%+.2f | 按键 %s   "
                    % (count, lx, ly, rx, ry, wl, wr, btn_text(btn_mask)))
            if not args.quiet and (now - last_print > 0.3 or line != last_line):
                last_print = now
                last_line = line
                sys.stdout.write("\r" + line)
                sys.stdout.flush()
    except KeyboardInterrupt:
        print("\n已退出，共收到 %d 个摇杆包" % count)
    finally:
        sock.close()


if __name__ == "__main__":
    main()
