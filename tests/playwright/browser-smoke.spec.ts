import { expect, test } from '@playwright/test';

test('browser harness can render static smoke content', async ({ page }) => {
  await page.setContent('<main><h1>Returns & Claims smoke harness</h1></main>');
  await expect(page.getByRole('heading', { name: 'Returns & Claims smoke harness' })).toBeVisible();
});
