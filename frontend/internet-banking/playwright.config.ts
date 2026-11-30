import { defineConfig } from '@playwright/test';
export default defineConfig({testDir:'./e2e',timeout:60_000,expect:{timeout:15_000},use:{baseURL:process.env.E2E_BASE_URL??'http://localhost:3000',browserName:'chromium',launchOptions:process.env.CHROME_PATH?{executablePath:process.env.CHROME_PATH}:undefined,trace:'retain-on-failure',screenshot:'only-on-failure'},reporter:'list',workers:1});
