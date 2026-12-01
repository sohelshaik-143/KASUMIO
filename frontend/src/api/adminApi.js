import api from './client';

export const adminApi = {
  // Session & MFA
  getSession: () => api.get('/admin/session').then(r => r.data),
  initiateMfaSetup: () => api.post('/admin/mfa/setup').then(r => r.data),
  confirmMfaSetup: (code) => api.post('/admin/mfa/confirm', { code }).then(r => r.data),
  reauth: (code) => api.post('/admin/mfa/reauth', { code }).then(r => r.data),
  changePassword: (payload) => api.post('/admin/session/change-password', payload).then(r => r.data),

  // Overview & Health
  getOverview: () => api.get('/admin/overview').then(r => r.data),
  getHealth: () => api.get('/admin/health').then(r => r.data),

  // Users
  listUsers: (params) => api.get('/admin/users', { params }).then(r => r.data),
  getUserDetail: (id) => api.get(`/admin/users/${id}`).then(r => r.data),
  suspendUser: (id, payload) => api.post(`/admin/users/${id}/suspend`, payload).then(r => r.data),
  reactivateUser: (id, payload) => api.post(`/admin/users/${id}/reactivate`, payload).then(r => r.data),
  addUserNote: (id, note) => api.post(`/admin/users/${id}/notes`, { note }).then(r => r.data),
  assignAdminRole: (id, payload, reauthToken) =>
    api.post(`/admin/users/${id}/admin-role`, payload, {
      headers: reauthToken ? { 'X-Admin-Reauth': reauthToken } : {},
    }).then(r => r.data),

  // Organizations / Recruiter Verification
  listOrganizations: (params) => api.get('/admin/organizations', { params }).then(r => r.data),
  getOrganizationDetail: (id) => api.get(`/admin/organizations/${id}`).then(r => r.data),
  transitionOrganization: (id, payload) => api.post(`/admin/organizations/${id}/transition`, payload).then(r => r.data),

  // Opportunities Moderation
  listOpportunities: (params) => api.get('/admin/opportunities', { params }).then(r => r.data),
  getOpportunityDetail: (id) => api.get(`/admin/opportunities/${id}`).then(r => r.data),
  moderateOpportunity: (id, payload) => api.post(`/admin/opportunities/${id}/moderate`, payload).then(r => r.data),

  // Trust & Safety Cases
  listCases: (params) => api.get('/admin/cases', { params }).then(r => r.data),
  createCase: (payload) => api.post('/admin/cases', payload).then(r => r.data),
  getCaseDetail: (id) => api.get(`/admin/cases/${id}`).then(r => r.data),
  transitionCase: (id, payload) => api.post(`/admin/cases/${id}/transition`, payload).then(r => r.data),
  addCaseNote: (id, note) => api.post(`/admin/cases/${id}/notes`, { note }).then(r => r.data),
  uploadCaseAttachment: (id, file) => {
    const fd = new FormData();
    fd.append('file', file);
    return api.post(`/admin/cases/${id}/attachments`, fd, {
      headers: { 'Content-Type': 'multipart/form-data' },
    }).then(r => r.data);
  },

  // Assessment Operations
  listAssessmentAttempts: (params) => api.get('/admin/assessments/attempts', { params }).then(r => r.data),
  getAssessmentAttemptDetail: (id) => api.get(`/admin/assessments/attempts/${id}`).then(r => r.data),
  correctAssessmentScore: (id, payload, reauthToken) =>
    api.post(`/admin/assessments/attempts/${id}/correct-score`, payload, {
      headers: reauthToken ? { 'X-Admin-Reauth': reauthToken } : {},
    }).then(r => r.data),

  // Audit Log
  listAuditLogs: (params) => api.get('/admin/audit', { params }).then(r => r.data),
  getAuditDetail: (id) => api.get(`/admin/audit/${id}`).then(r => r.data),
  exportAuditCsv: (params) => api.get('/admin/audit/export', { params, responseType: 'blob' }).then(r => r.data),

  // Settings, Roles, Flags
  listRoles: () => api.get('/admin/settings/roles').then(r => r.data),
  updateRolePermissions: (roleName, payload, reauthToken) =>
    api.put(`/admin/settings/roles/${roleName}/permissions`, payload, {
      headers: reauthToken ? { 'X-Admin-Reauth': reauthToken } : {},
    }).then(r => r.data),
  listFlags: () => api.get('/admin/settings/flags').then(r => r.data),
  updateFlag: (key, payload, reauthToken) =>
    api.put(`/admin/settings/flags/${key}`, payload, {
      headers: reauthToken ? { 'X-Admin-Reauth': reauthToken } : {},
    }).then(r => r.data),
  listConfig: () => api.get('/admin/settings/config').then(r => r.data),
  updateConfig: (key, payload, reauthToken) =>
    api.put(`/admin/settings/config/${key}`, payload, {
      headers: reauthToken ? { 'X-Admin-Reauth': reauthToken } : {},
    }).then(r => r.data),
};
