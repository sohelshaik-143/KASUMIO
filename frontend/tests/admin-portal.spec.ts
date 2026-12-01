import { test, expect } from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';

test.describe('Admin Portal UI & Accessibility', () => {
  test('unauthenticated /admin redirects to /login', async ({ page }) => {
    await page.goto('/admin');
    await expect(page).toHaveURL(/\/login/);
  });

  test('renders Admin Overview and passes axe WCAG AA checks with mocked admin APIs', async ({ page }) => {
    // Seed localStorage auth session for ADMIN role
    await page.addInitScript(() => {
      localStorage.setItem('kasumio_token', 'test-admin-jwt');
      localStorage.setItem('kasumio_user', JSON.stringify({
        id: 1,
        email: 'owner@kasumio.com',
        role: 'ADMIN',
        fullName: 'Platform Owner',
        status: 'ACTIVE',
      }));
    });

    await page.route('**/api/me', async route => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ id: 1, email: 'owner@kasumio.com', role: 'ADMIN', fullName: 'Platform Owner', status: 'ACTIVE' }),
      });
    });

    await page.route('**/api/admin/session', async route => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          userId: 1,
          email: 'owner@kasumio.com',
          roleName: 'PLATFORM_OWNER',
          permissions: ['users.read', 'users.suspend', 'recruiters.verify', 'opportunities.moderate', 'cases.manage', 'assessments.monitor', 'health.read', 'audit.read', 'flags.manage'],
          mfaEnabled: true,
        }),
      });
    });

    await page.route('**/api/admin/overview', async route => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          counts: { students: 12, recruiters: 4, pendingOrganizations: 1, pendingOpportunities: 2, activeOpportunities: 5, openCases: 1, failedJobs: 0, pendingJobs: 0 },
          recentAudit: [],
          health: { overall: 'HEALTHY', database: { status: 'HEALTHY', latencyMs: 2 }, disk: { status: 'HEALTHY' }, outbox: { status: 'HEALTHY' }, codeJudge: { status: 'UNAVAILABLE' } },
        }),
      });
    });

    await page.goto('/admin');
    await expect(page.getByRole('heading', { name: 'Control Room Overview' })).toBeVisible();

    const results = await new AxeBuilder({ page }).analyze();
    expect(results.violations).toEqual([]);
  });
});
