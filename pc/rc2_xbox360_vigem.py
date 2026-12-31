# -*- coding: utf-8 -*-
"""
大疆 RC2 摇杆 App（v0.0.7）的 UDP 数据 -> 虚拟 Xbox 360 手柄（Windows）

配套 App：com.example.djirc2joysender，同一个 UDP 端口（默认 8080）收到四种 UTF-8 文本包：
    摇杆包：  lx,ly,rx,ry      -1.000 ~ 1.000    50 次/秒
    波轮包：  W,wl,wr          -1.000 ~ 1.000    变化时发送
    按键包：  B,mask           位图：1=C1 2=C2 4=半按拍照 8=全按拍照
                                    16=录像 32=返航 64=CNS（合并单键）
    档位包：  CNS,n            n：0=C 1=N 2=S（分开三键 / 滑条 模式发）

虚拟手柄：
    用 ViGEmBus 驱动 + vgamepad 库，在 Windows 设备管理器 / 游戏控制器里
    显示为 “Xbox 360 Controller for Windows”（标准 XInput 手柄），
    游戏和 FPV 模拟器会把它当成一只真正的 Xbox 360 手柄。

环境准备（Windows）：
    1. 安装 ViGEmBus 驱动：https://github.com/nefarius/ViGEmBus/releases
       下载 ViGEmBus_*_x64.msi 安装（装完建议重启一次）
    2. pip install vgamepad
    3. 运行：
           python rc2_xbox360_vigem.py                  # 默认监听 UDP 8080
           python rc2_xbox360_vigem.py --port 8080
           python rc2_xbox360_vigem.py --invert-y       # 如果模拟器里上下反了就加上
           python rc2_xbox360_vigem.py --dump           # 不装驱动也能先看数据（只打印）
           python rc2_xbox360_vigem.py --quiet          # 不打印状态

按键映射（App -> Xbox 360）：
    左摇杆 lx, ly        -> 左摇杆 X, Y（ly 取反：App 向下为正，XInput 向上为正）
    右摇杆 rx, ry        -> 右摇杆 X, Y（同理取反）
    左波轮 wl            -> 左扳机 LT（只取正方向：wl>0 时 0~255）
    右波轮 wr            -> 右扳机 RT（只取正方向：wr>0 时 0~255）
    C1                   -> LB
    C2                   -> RB
    半按拍照             -> 左摇杆按下（LS）
    全按拍照             -> A
    录像                 -> B
    返航                 -> BACK
    CNS（合并单键）      -> START
    CNS 档位 C / N / S   -> 十字键 左 / 上 / 右（同一时间只亮一个）

安全保护：
    超过 --timeout 秒（默认 0.6 秒）没收到任何包，自动把摇杆回中、松开所有按键。
"""

import argparse
import socket
import time

# App 按键位 -> vgamepad 的 XUSB_BUTTON 枚举名
BUTTON_NAMES = [
    "XUSB_GAMEPAD_LEFT_SHOULDER",   # bit0 C1
    "XUSB_GAMEPAD_RIGHT_SHOULDER",  # bit1 C2
    "XUSB_GAMEPAD_LEFT_THUMB",      # bit2 半按拍照
    "XUSB_GAMEPAD_A",               # bit3 全按拍照
    "XUSB_GAMEPAD_B",               # bit4 录像
    "XUSB_GAMEPAD_BACK",            # bit5 返航
    "XUSB_GAMEPAD_START",           # bit6 CNS（合并单键）
]

APP_BTN_NAMES = ["C1", "C2", "半按拍照", "全按拍照", "录像", "返航", "CNS"]

# CNS 档位 -> 十字键
GEAR_NAMES = ["C", "N", "S"]
GEAR_BUTTONS = {
    0: "XUSB_GAMEPAD_DPAD_LEFT",    # C 档
    1: "XUSB_GAMEPAD_DPAD_UP",      # N 档
    2: "XUSB_GAMEPAD_DPAD_RIGHT",   # S 档
}


class PadState:
    """当前从 UDP 解析出来的手柄状态"""

    def __init__(self):
        self.lx = 0.0
        self.ly = 0.0
        self.rx = 0.0
        self.ry = 0.0
        self.wl = 0.0
        self.wr = 0.0
        self.mask = 0          # B,mask 的按键位图
        self.gear = 1          # CNS 档位：0=C 1=N 2=S
        self.has_gear = False  # 是否收到过 CNS,n 包

    def describe(self):
        btns = [APP_BTN_NAMES[i] for i in range(len(APP_BTN_NAMES)) if (self.mask >> i) & 1]
        gear = ("CNS=" + GEAR_NAMES[self.gear]) if self.has_gear else "CNS=-"
        return "X %+.2f Y %+.2f RX %+.2f RY %+.2f | 波轮 %+.2f,%+.2f | 按键 %s | %s" % (
            self.lx, self.ly, self.rx, self.ry, self.wl, self.wr,
            "+".join(btns) if btns else "-", gear,
        )


def parse_packet(text, st):
    """解析一包 UDP 文本；认出来的返回 True"""
    parts = text.split(",")

    # 按键包：B,mask
    if len(parts) == 2 and parts[0] == "B":
        try:
            st.mask = int(parts[1])
        except ValueError:
            return False
        return True

    # 档位包：CNS,n
    if len(parts) == 2 and parts[0] == "CNS":
        try:
            g = int(parts[1])
        except ValueError:
            return False
        st.gear = max(0, min(2, g))
        st.has_gear = True
        return True

    # 波轮包：W,wl,wr
    if len(parts) == 3 and parts[0] == "W":
        try:
            st.wl = float(parts[1])
            st.wr = float(parts[2])
        except ValueError:
            return False
        return True

    # 摇杆包：lx,ly,rx,ry
    if len(parts) == 4:
        try:
            st.lx, st.ly, st.rx, st.ry = (float(p) for p in parts)
        except ValueError:
            return False
        return True

    return False


class Xbox360Out:
    """通过 ViGEmBus + vgamepad 输出一个虚拟 Xbox 360 手柄"""

    def __init__(self, invert_y=False, dead=0.03):
        try:
            import vgamepad as vg
        except ImportError:
            raise RuntimeError(
                "缺少 vgamepad，请先在命令行执行：pip install vgamepad\n"
                "（还需要安装 ViGEmBus 驱动，见脚本顶部说明；只想看数据可加 --dump）"
            )
        self.vg = vg
        self.pad = vg.VX360Gamepad()
        self.invert_y = invert_y
        self.dead = dead
        self.applied_mask = 0
        self.applied_gear = None
        self.btn = {}
        for name in BUTTON_NAMES + list(GEAR_BUTTONS.values()):
            self.btn[name] = getattr(vg.XUSB_BUTTON, name)

    def _s16(self, v, invert=False):
        v = max(-1.0, min(1.0, v))
        if abs(v) < self.dead:
            v = 0.0
        if invert:
            v = -v
        return int(round(v * 32767))

    @staticmethod
    def _trig(v):
        # 波轮只取正方向：0 -> 0，+1 -> 255
        v = max(0.0, min(1.0, v))
        return int(round(v * 255))

    def apply(self, st):
        pad = self.pad

        # 摇杆
        pad.left_joystick(
            x_value=self._s16(st.lx),
            y_value=self._s16(st.ly, self.invert_y),
        )
        pad.right_joystick(
            x_value=self._s16(st.rx),
            y_value=self._s16(st.ry, self.invert_y),
        )

        # 波轮 -> 扳机
        pad.left_trigger(value=self._trig(st.wl))
        pad.right_trigger(value=self._trig(st.wr))

        # 按键位图：只对发生变化的位做 press / release
        mask = st.mask
        changed = mask ^ self.applied_mask
        for i, name in enumerate(BUTTON_NAMES):
            bit = 1 << i
            if changed & bit:
                if mask & bit:
                    pad.press_button(button=self.btn[name])
                else:
                    pad.release_button(button=self.btn[name])
        self.applied_mask = mask

        # CNS 档位 -> 十字键（分开三键 / 滑条 模式才有 CNS,n 包）
        gear = st.gear if st.has_gear else None
        if gear != self.applied_gear:
            for g, name in GEAR_BUTTONS.items():
                if g == gear:
                    pad.press_button(button=self.btn[name])
                else:
                    pad.release_button(button=self.btn[name])
            self.applied_gear = gear

        pad.update()

    def reset(self):
        try:
            self.pad.reset()
            self.pad.update()
        except Exception:
            pass


def main():
    ap = argparse.ArgumentParser(description="RC2 App UDP -> 虚拟 Xbox 360 手柄（ViGEmBus）")
    ap.add_argument("--port", type=int, default=8080, help="UDP 监听端口，默认 8080（和 App 里填的一致）")
    ap.add_argument("--invert-y", action="store_true", help="Y 轴取反（模拟器里上下相反时用）")
    ap.add_argument("--deadzone", type=float, default=0.03, help="摇杆死区，默认 0.03")
    ap.add_argument("--timeout", type=float, default=0.6, help="超过多少秒没收到包就自动回中，默认 0.6")
    ap.add_argument("--dump", action="store_true", help="只打印收到的数据，不创建虚拟手柄")
    ap.add_argument("--quiet", action="store_true", help="不打印实时状态")
    args = ap.parse_args()

    out = None
    if not args.dump:
        try:
            out = Xbox360Out(invert_y=args.invert_y, dead=args.deadzone)
        except Exception as e:
            print("创建虚拟 Xbox 360 手柄失败：%s" % e)
            return
        print("虚拟 Xbox 360 手柄已创建（设备名：Xbox 360 Controller for Windows）")
    else:
        print("DUMP 模式：只打印数据，不创建虚拟手柄")

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        sock.bind(("0.0.0.0", args.port))
    except OSError as e:
        print("UDP 端口 %d 绑定失败：%s" % (args.port, e))
        if out:
            out.reset()
        return
    sock.settimeout(0.02)

    print("=" * 72)
    print("监听 UDP 0.0.0.0:%d  ->  %s" % (args.port, "只打印（--dump）" if args.dump else "虚拟 Xbox 360 手柄"))
    print("App 里电脑 IP 填这台电脑的局域网 IP，端口填 %d，点「测试通信」→ 打开开关" % args.port)
    print("等手机发数据…… Ctrl+C 退出")
    print("=" * 72)

    st = PadState()
    last_rx = 0.0
    last_print = 0.0
    count = 0
    neutralized = True
    last_line = ""

    try:
        while True:
            now = time.time()
            data = None
            try:
                data, _addr = sock.recvfrom(2048)
            except socket.timeout:
                pass

            if data is not None:
                text = data.decode("utf-8", "ignore").strip()
                if parse_packet(text, st):
                    count += 1
                    last_rx = now
                    neutralized = False
                    if out is not None:
                        out.apply(st)

            # 看门狗：太久没收到包 -> 全部回中 / 松开
            if out is not None and not neutralized and (now - last_rx) > args.timeout:
                st = PadState()
                out.apply(st)
                neutralized = True
                if not args.quiet:
                    print("\n[看门狗] %.1f 秒没收到数据，已自动回中" % args.timeout)

            # 状态打印（最多每 0.25 秒一次，内容变了才刷）
            if not args.quiet and (now - last_print) > 0.25:
                last_print = now
                line = "包 %-7d | %s" % (count, st.describe())
                if line != last_line:
                    last_line = line
                    print("\r" + line.ljust(110), end="", flush=True)
    except KeyboardInterrupt:
        print("\n已退出，共处理 %d 个包" % count)
    finally:
        sock.close()
        if out is not None:
            out.reset()


if __name__ == "__main__":
    main()