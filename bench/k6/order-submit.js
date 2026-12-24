import http from 'k6/http';
import { check } from 'k6';

function randomIntBetween(min, max) {
  return Math.floor(Math.random() * (max - min + 1)) + min;
}

const BASE_URL = __ENV.BASE_URL || 'http://host.docker.internal:18080';
const RATE = Number(__ENV.RATE || 200);
const DURATION = __ENV.DURATION || '15s';
const PRE_ALLOCATED_VUS = Number(__ENV.PRE_ALLOCATED_VUS || 50);
const MAX_VUS = Number(__ENV.MAX_VUS || 400);
const USER_POOL = Number(__ENV.USER_POOL || 20);
const ADMIN_USERNAME = __ENV.ADMIN_USERNAME || 'admin';
const ADMIN_PASSWORD = __ENV.ADMIN_PASSWORD || 'admin123';

export const options = {
  scenarios: {
    order_submit: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: PRE_ALLOCATED_VUS,
      maxVUs: MAX_VUS,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.001'],
    http_req_duration: ['p(99)<500'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(50)', 'p(95)', 'p(99)'],
};

function jsonHeaders(token) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  return headers;
}

function api(method, path, token, body) {
  const res = body === undefined
    ? http.request(method, `${BASE_URL}${path}`, null, { headers: jsonHeaders(token) })
    : http.request(method, `${BASE_URL}${path}`, JSON.stringify(body), { headers: jsonHeaders(token) });
  if (res.status !== 200) {
    throw new Error(`${method} ${path} failed: HTTP ${res.status} ${res.body}`);
  }
  const payload = res.json();
  if (payload.code !== 0) {
    throw new Error(`${method} ${path} failed: ${payload.message}`);
  }
  return payload.data;
}

export function setup() {
  const admin = api('POST', '/api/auth/login', null, {
    username: ADMIN_USERNAME,
    password: ADMIN_PASSWORD,
  });
  const adminToken = admin.accessToken;
  const suffix = `${Date.now()}-${randomIntBetween(1000, 9999)}`;
  const category = api('POST', '/api/admin/categories', adminToken, {
    name: `下单压测分类-${suffix}`,
    sortOrder: 999,
  });
  const product = api('POST', '/api/admin/products', adminToken, {
    categoryId: category.id,
    name: `下单压测商品-${suffix}`,
    description: 'M5 下单写接口压测数据',
    imageUrl: '',
    price: 1.0,
    stock: 99999999,
  });
  api('PATCH', `/api/admin/products/${product.id}/status`, adminToken, { status: 'ON_SALE' });

  const tokens = [];
  for (let i = 0; i < USER_POOL; i += 1) {
    const username = `bench_${suffix.replace(/[^0-9]/g, '')}_${i}`.slice(0, 30);
    api('POST', '/api/auth/register', null, { username, password: 'bench1234' });
    const login = api('POST', '/api/auth/login', null, { username, password: 'bench1234' });
    tokens.push(login.accessToken);
  }
  return { productId: product.id, tokens };
}

export default function (data) {
  const token = data.tokens[(__VU - 1 + __ITER) % data.tokens.length];
  const idempotencyKey = `bench-${__VU}-${__ITER}-${Date.now()}-${randomIntBetween(1000, 9999)}`;
  const payload = JSON.stringify({
    items: [{ productId: data.productId, quantity: 1 }],
    receiverName: '压测收货人',
    receiverPhone: '13800138000',
    receiverAddress: '上海市浦东新区压测路 1 号',
  });
  const res = http.post(`${BASE_URL}/api/orders`, payload, {
    headers: {
      ...jsonHeaders(token),
      'Idempotency-Key': idempotencyKey,
    },
    tags: { name: 'order-submit' },
  });
  check(res, {
    'status is 200': (r) => r.status === 200,
    'code is 0': (r) => r.status === 200 && r.json('code') === 0,
    'order accepted asynchronously': (r) => r.status === 200 && r.json('data.orderNo') !== undefined,
  });
}

export function teardown() {
  const res = http.get(`${BASE_URL}/actuator/prometheus`);
  const values = {};
  for (const line of res.body.split('\n')) {
    if (!line.startsWith('flashmall_orders_')) continue;
    const value = Number(line.trim().split(/\s+/).pop());
    if (Number.isNaN(value)) continue;
    const match = line.match(/result="([^"]+)"/);
    const result = match ? match[1] : 'unknown';
    if (line.includes('flashmall_orders_submitted_total')) {
      values[`submitted_${result}`] = (values[`submitted_${result}`] || 0) + value;
    } else if (line.includes('flashmall_orders_total')) {
      // Micrometer maps flashmall.orders.created to flashmall_orders_total in Prometheus.
      values[`created_${result}`] = (values[`created_${result}`] || 0) + value;
    }
  }
  console.log(`ORDER_METRICS=${JSON.stringify(values)}`);
  return { orderMetrics: values };
}

export function handleSummary(data) {
  const metrics = data.metrics;
  const summary = {
    metrics: {
      http_req_duration_p50: metrics.http_req_duration?.values?.['p(50)'],
      http_req_duration_p95: metrics.http_req_duration?.values?.['p(95)'],
      http_req_duration_p99: metrics.http_req_duration?.values?.['p(99)'],
      http_req_failed_rate: metrics.http_req_failed?.values?.rate,
      http_reqs: metrics.http_reqs?.values?.count,
      http_reqs_rate: metrics.http_reqs?.values?.rate,
    },
  };
  return {
    stdout: `\nORDER_SUBMIT_SUMMARY ${JSON.stringify(summary)}\n`,
  };
}
