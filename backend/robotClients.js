/**
 * Google's pre-launch test robots, emulators and our own smoke/verify clients, told apart by the device name the app
 * registers with (extension_clients.client_name). Their refused requests are not reported: all 10 "wrong linking code"
 * refusals of 17-24 Dec 2026 came from Google's OnePlus8Pro robot typing a random code, each within two minutes of
 * that robot registering, and were counted as real users' failures.
 */
const ROBOT_NAME = /OnePlus8Pro|IN202[35]|HRY-LX1T|OnePlus A0001|sdk_gphone|Android SDK built|VirtualBox|QEMU|emulator|^smoke-test|^verify-/i;

export function isRobotClientName(name) {
    return typeof name === 'string' && ROBOT_NAME.test(name);
}
