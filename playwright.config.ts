import { defineConfig, devices } from '@playwright/test';

const baseUrl = process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8080';
const bootRunCommand = process.platform === 'win32' ? 'gradlew.bat bootRun' : './gradlew bootRun';
const serverPort = serverPortFromBaseUrl(baseUrl);

function serverPortFromBaseUrl(url: string): string {
  const parsed = new URL(url);
  if (parsed.port) {
    return parsed.port;
  }
  return parsed.protocol === 'https:' ? '443' : '80';
}

export default defineConfig({
  testDir: './tests/playwright',
  reporter: [['list']],
  webServer: {
    command: bootRunCommand,
    url: `${baseUrl}/actuator/health`,
    timeout: 120_000,
    reuseExistingServer: !process.env.CI,
    env: {
      ...process.env,
      PORT: serverPort,
      SELF_REGISTRATION_ENABLED: 'true',
      SESSION_SECRET: 'placeholder-session-secret',
      API_KEY_PEPPER: 'placeholder-api-key-pepper',
      ADMIN_BOOTSTRAP_EMAIL: 'admin@example.com',
      ADMIN_BOOTSTRAP_PASSWORD: 'placeholder-admin-password'
    }
  },
  use: {
    trace: 'on-first-retry'
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] }
    }
  ]
});
