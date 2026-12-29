import api from './client';

export const verifierApi = {
  getProfile: async () => {
    const res = await api.get('/verifier/profile');
    return res.data;
  },

  listCases: async () => {
    const res = await api.get('/verifier/cases');
    return res.data;
  },

  getCase: async (caseId) => {
    const res = await api.get(`/verifier/cases/${caseId}`);
    return res.data;
  },

  claimCase: async (caseId) => {
    const res = await api.post(`/verifier/cases/${caseId}/claim`);
    return res.data;
  },

  submitDecision: async (caseId, payload) => {
    const res = await api.post(`/verifier/cases/${caseId}/decisions`, payload);
    return res.data;
  },
};
