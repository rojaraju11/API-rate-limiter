import http from 'k6/http';
import { Counter, Rate } from 'k6/metrics';

const rejected = new Counter('rejected_requests');
const accepted = new Counter('accepted_requests');
const rejectionRate = new Rate('rejection_rate');
const hosts = (__ENV.HOSTS || 'http://localhost:8080').split(',');
const clients = Number(__ENV.CLIENTS || 1);

export const options = {
  vus: Number(__ENV.VUS || 5),
  duration: __ENV.DURATION || '15s',
  thresholds: { http_req_failed: ['rate==0'], accepted_requests: ['count>0'] },
};

http.setResponseCallback(http.expectedStatuses(200, 429));

export default function () {
  const host = hosts[(__VU + __ITER) % hosts.length];
  const key = 'load-' + ((__VU - 1 + __ITER) % clients);
  const response = http.get(host + '/api/demo', { headers: { 'X-API-Key': key } });
  rejected.add(response.status === 429 ? 1 : 0);
  accepted.add(response.status === 200 ? 1 : 0);
  rejectionRate.add(response.status === 429);
}
