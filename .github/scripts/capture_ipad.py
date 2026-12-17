"""Run the bundled street replay in a real iPad simulator on Apple Silicon."""

import json
from pathlib import Path
import subprocess
import sys
import time


def simctl(*args, timeout=120, stream=False):
    print("simctl", args[0], flush=True)
    result = subprocess.run(["xcrun", "simctl", *args], check=True, text=True,
                            timeout=timeout, stdout=None if stream else subprocess.PIPE)
    return (result.stdout or "").strip()


def select_ipad(runtimes):
    choices = []
    for runtime, devices in runtimes.items():
        if ".iOS-" not in runtime:
            continue
        version = tuple(map(int, runtime.split(".iOS-")[-1].split("-")))
        for device in devices:
            name = device["name"]
            if name.startswith("iPad") and device.get("isAvailable", True):
                choices.append((version, "Pro 11" in name, "Pro" in name, name, device["udid"]))
    if not choices:
        raise RuntimeError("No iPad simulator installed")
    version, _, _, name, udid = max(choices)
    print(f"Using {name}, iPadOS {'.'.join(map(str, version))}", flush=True)
    return udid


def main(app, output):
    if not (app / "Solclair").is_file():
        raise FileNotFoundError(f"Missing simulator executable in {app}")
    output.mkdir(parents=True, exist_ok=True)
    device = select_ipad(json.loads(simctl("list", "devices", "available", "-j"))["devices"])
    bundle = "com.solclair.pad"
    try:
        simctl("bootstatus", device, "-b", timeout=600, stream=True)
        simctl("install", device, app)
        for mode, args in [("low-vision", []), ("sighted", ["-SolclairSighted"]),
                           ("entry", ["-SolclairEntry"])]:
            launch = simctl("launch", "--terminate-running-process", device, bundle,
                            "-SolclairLandscape", *args)
            print(launch, mode, flush=True)
            pid = launch.split()[-1]
            # Allow the video decoder to fill its cache and the first depth tracks to settle.
            time.sleep(9)
            simctl("io", device, "screenshot", "--type=png", output / f"ipad-{mode}.png")
            if mode != "entry":
                time.sleep(4)
                simctl("io", device, "screenshot", "--type=png", output / f"ipad-{mode}-later.png")
            processes = simctl("spawn", device, "launchctl", "list", timeout=40).splitlines()
            if not any(bundle in line and line.split()[0] == pid for line in processes):
                raise RuntimeError(f"Solclair exited during the {mode} preview")
    finally:
        try:
            simctl("shutdown", device, timeout=30)
        except subprocess.SubprocessError as error:
            print(f"Simulator shutdown on ephemeral runner: {error}", flush=True)


if __name__ == "__main__":
    main(Path(sys.argv[1]).resolve(), Path(sys.argv[2]))
