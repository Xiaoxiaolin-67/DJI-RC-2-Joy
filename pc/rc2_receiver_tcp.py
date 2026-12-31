# -*- coding: utf-8 -*-
"""
大疆 RC2 摇杆 + 波轮 + 按键 -> vJoy 虚拟手柄（WiFi / TCP 接收端，配套 App v0.1.2 的「WiFi 输出」）

App 的「WiFi 输出（TCP）」会主动连到本脚本监听的 IP:端口（默认 0.0.0.0:8080），
数据格式和 UDP 版 rc2_receiver_v22.py 完全一样，只是每条后面多一个换行（\\n）：

    摇杆包：  lx,ly,rx,ry           -1.000 ~ 1.000      50 次/秒
    波轮包：  W,wl,wr               -1.000 ~ 1.000      变化时发送
    按键包：  B,mask                位图：1=C1 2=C2 4=半按拍照 8=全按拍照
                                        16=录像 32=返航 64=CNS
    模式包：  CNS,<gear>            0=C 1=N 2=S（分开三键 / 滑条形态才会发）

用法：
    python rc2_receiver_tcp.py
    python rc2_receiver_tcp.py --dump        # 不装 vJoy 也能先看数据
    python rc2_receiver_tcp.py --port 8080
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


def handle_line(text, ctx):
    """处理一行数据；ctx 是保存状态 / 输出设备的 dict"""
    parts = text.split(",")

    # 按键包
    if len(parts) == 2 and parts[0] == "B":
        try:
            mask = int(parts[1])
        except ValueError:
            return
        ctx["btn_mask"] = mask
        joy = ctx["joy"]
        pyvjoy = ctx["pyvjoy"]
        if joy is not None and mask != ctx["last_btn_mask"]:
            for i in range(len(BTN_NAMES)):
                joy.set_button(i + 1, 1 if (mask >> i) & 1 else 0)
            ctx["last_btn_mask"] = mask
        if ctx["dump"] and mask != ctx["last_btn_mask_dump"]:
            ctx["last_btn_mask_dump"] = mask
            print("按键：%s（mask=%d）" % (btn_text(mask), mask))
        return

    # 波轮包
    if len(parts) == 3 and parts[0] == "W":
        try:
            wl, wr = float(parts[1]), float(parts[2])
        except ValueError:
            return
        ctx["wl"], ctx["wr"] = wl, wr
        joy = ctx["joy"]
        if joy is not None:
            joy.set_axis(ctx["slider0"], to_vjoy(wl, 0.01))
            joy.set_axis(ctx["slider1"], to_vjoy(wr, 0.01))
        if ctx["dump"]:
            print("波轮：左 %+.2f  右 %+.2f" % (wl, wr))
        return

    # CNS 档位包
    if len(parts) == 2 and parts[0] == "CNS":
        try:
            ctx["cns"] = int(parts[1])
        except ValueError:
            return
        if ctx["dump"]:
            print("CNS 档位：%d" % ctx["cns"])
        return

    # 摇杆包
    if len(parts) != 4:
        return
    try:
        lx, ly, rx, ry = (float(p) for p in parts)
    except ValueError:
        return
    ctx["count"] += 1
    joy = ctx["joy"]
    pyvjoy = ctx["pyvjoy"]
    if joy is not None:
        joy.set_axis(pyvjoy.HID_USAGE_X, to_vjoy(lx))
        joy.set_axis(pyvjoy.HID_USAGE_Y, to_vjoy(ly))
        joy.set_axis(pyvjoy.HID_USAGE_RX, to_vjoy(rx))
        joy.set_axis(pyvjoy.HID_USAGE_RY, to_vjoy(ry))

    now = time.time()
    count = ctx["count"]
    line = ("包 %-7d | X %+.2f Y %+.2f RX %+.2f RY %+.2f | 波轮 %+.2f,%+.2f | 按键 %s   "
            % (count, lx, ly, rx, ry, ctx["wl"], ctx["wr"], btn_text(ctx["btn_mask"])))
    if not ctx["quiet"] and (now - ctx["last_print"] > 0.3 or line != ctx["last_line"]):
        ctx["last_print"] = now
        ctx["last_line"] = line
        sys.stdout.write("\r" + line)
        sys.stdout.flush()


def main():
    parser = argparse.ArgumentParser(description="RC2 摇杆+波轮+按键 TCP(WiFi) 接收 -> vJoy")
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

    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        srv.bind(("0.0.0.0", args.port))
    except OSError as e:
        print("端口 %d 绑定失败：%s" % (args.port, e))
        return
    srv.listen(1)

    print("=" * 66)
    if args.dump:
        print("DUMP 模式：TCP 0.0.0.0:%d（只打印，不写 vJoy）" % args.port)
    else:
        print("TCP 0.0.0.0:%d  ->  vJoy Device %d" % (args.port, args.device))
    print("等 App 的「WiFi 输出（TCP）」连进来…… Ctrl+C 退出")
    print("=" * 66)

    ctx = {
        "joy": joy, "pyvjoy": pyvjoy, "dump": args.dump, "quiet": args.quiet,
        "slider0": slider0, "slider1": slider1,
        "count": 0, "btn_mask": 0, "last_btn_mask": -1, "last_btn_mask_dump": -1,
        "wl": 0.0, "wr": 0.0, "cns": 1,
        "last_print": 0.0, "last_line": None,
    }

    try:
        while True:
            conn, addr = srv.accept()
            print("\nApp 已连接：%s:%d" % addr)
            buf = b""
            conn.settimeout(1.0)
            try:
                while True:
                    try:
                        data = conn.recv(4096)
                    except socket.timeout:
                        continue
                    if not data:
                        break
                    buf += data
                    while b"\n" in buf:
                        raw, buf = buf.split(b"\n", 1)
                        text = raw.decode("utf-8", "ignore").strip()
                        if not text:
                            continue
                        if args.invert_y:
                            parts = text.split(",")
                            if len(parts) == 4:
                                try:
                                    lx, ly, rx, ry = (float(p) for p in parts)
                                    text = "%.3f,%.3f,%.3f,%.3f" % (lx, -ly, rx, -ry)
                                except ValueError:
                                    pass
                        handle_line(text, ctx)
            except (ConnectionResetError, BrokenPipeError):
                pass
            finally:
                conn.close()
            print("\nApp 已断开，等它重新连进来……（共收到 %d 个摇杆包）" % ctx["count"])
    except KeyboardInterrupt:
        print("\n已退出，共收到 %d 个摇杆包" % ctx["count"])
    finally:
        srv.close()


if __name__ == "__main__":
    main()