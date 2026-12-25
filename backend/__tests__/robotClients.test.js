import { describe, it, expect } from 'vitest';
import { isRobotClientName } from '../robotClients.js';

describe('isRobotClientName', () => {
    it('knows Google robots, emulators and our test clients', () => {
        for (const n of ['OnePlus8Pro', 'OnePlus OnePlus8Pro', 'HRY-LX1T', 'sdk_gphone16k_arm64', 'Android SDK built for arm64', 'VirtualBox', 'smoke-test-1', 'verify-link-ANDROID']) {
            expect(isRobotClientName(n), n).toBe(true);
        }
    });
    it('leaves people alone', () => {
        for (const n of ['Galaxy A17 5G', 'A05 de Axel', 'mac-arm64', 'win-x86-64', 'Xiaomi 17T', 'Pixel 9 Pro', '', null, undefined]) {
            expect(isRobotClientName(n), String(n)).toBe(false);
        }
    });
});
