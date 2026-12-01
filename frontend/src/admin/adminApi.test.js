import { describe, it, expect, vi, beforeEach } from 'vitest';
import api from '../api/client';
import { adminApi } from '../api/adminApi';

describe('adminApi client surface', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('calls /admin/session for session metadata', async () => {
    const getSpy = vi.spyOn(api, 'get').mockResolvedValue({ data: { roleName: 'PLATFORM_OWNER', permissions: ['users.read'] } });
    const res = await adminApi.getSession();
    expect(getSpy).toHaveBeenCalledWith('/admin/session');
    expect(res.roleName).toBe('PLATFORM_OWNER');
  });

  it('forwards X-Admin-Reauth header on sensitive role assignment', async () => {
    const postSpy = vi.spyOn(api, 'post').mockResolvedValue({ data: { userId: 2, adminRole: 'AUDITOR' } });
    await adminApi.assignAdminRole(2, { adminRoleName: 'AUDITOR', reason: 'Assigning auditor permissions' }, 'reauth-tok');
    expect(postSpy).toHaveBeenCalledWith(
      '/admin/users/2/admin-role',
      { adminRoleName: 'AUDITOR', reason: 'Assigning auditor permissions' },
      { headers: { 'X-Admin-Reauth': 'reauth-tok' } }
    );
  });

  it('calls /admin/audit/export with blob responseType', async () => {
    const getSpy = vi.spyOn(api, 'get').mockResolvedValue({ data: new Blob(['id\n1']) });
    await adminApi.exportAuditCsv({ actor: 'owner' });
    expect(getSpy).toHaveBeenCalledWith('/admin/audit/export', {
      params: { actor: 'owner' },
      responseType: 'blob',
    });
  });
});
