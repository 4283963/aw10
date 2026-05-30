import axios from 'axios';

const api = axios.create({
  baseURL: '/api',
  timeout: 10000,
});

export const getConnections = () => api.get('/audit/connections');
export const getIllegalConnections = () => api.get('/audit/connections/illegal');
export const getConnectionsByContainer = (containerId) => 
  api.get(`/audit/connections/container/${containerId}`);
export const getTopology = () => api.get('/audit/topology');
export const getQueueMetrics = () => api.get('/audit/metrics');

export const getWhitelists = () => api.get('/whitelist');
export const getWhitelist = (id) => api.get(`/whitelist/${id}`);
export const createWhitelist = (data) => api.post('/whitelist', data);
export const updateWhitelist = (id, data) => api.put(`/whitelist/${id}`, data);
export const deleteWhitelist = (id) => api.delete(`/whitelist/${id}`);

export const blockConnection = (data) => api.post('/block', data);
export const unblockConnection = (id) => api.post(`/block/${id}/unblock`);
export const getBlockRules = () => api.get('/block');
export const getActiveBlockRules = () => api.get('/block/active');
export const getBlockRulesByContainer = (containerId) => api.get(`/block/container/${containerId}`);
export const getProbeStatus = () => api.get('/block/status');

export default api;
