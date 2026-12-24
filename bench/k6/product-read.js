import http from 'k6/http';
import { check } from 'k6';

function randomIntBetween(min, max) {
  return Math.floor(Math.random() * (max - min + 1)) + min;
}

const BASE_URL = __ENV.BASE_URL || 'http://host.docker.internal:18080';
const RATE = Number(__ENV.RATE || 2000);
const DURATION = __ENV.DURATION || '20s';
const PRE_ALLOCATED_VUS = Number(__ENV.PRE_ALLOCATED_VUS || 100);
const MAX_VUS = Number(__ENV.MAX_VUS || 600);
const ADMIN_USERNAME = __ENV.ADMIN_USERNAME || 'admin';
const ADMIN_PASSWORD = __ENV.ADMIN_PASSWORD || 'admin123';

export const options = {
  scenarios: {
    product_read: {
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
    http_req_duration: ['p(99)<200'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(50)', 'p(95)', 'p(99)'],
};

function jsonHeaders(token) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  return headers;
}

function api(method, path, token, body) {
  const params = { headers: jsonHeaders(token) };
  if (body !== undefined) params.headers = jsonHeaders(token);
  const res = body === undefined
    ? http.request(method, `${BASE_URL}${path}`, null, params)
    : http.request(method, `${BASE_URL}${path}`, JSON.stringify(body), params);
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
  const login = api('POST', '/api/auth/login', null, {
    username: ADMIN_USERNAME,
    password: ADMIN_PASSWORD,
  });
  const adminToken = login.accessToken;
  const suffix = `${Date.now()}-${randomIntBetween(1000, 9999)}`;
  const category = api('POST', '/api/admin/categories', adminToken, {
    name: `压测分类-${suffix}`,
    sortOrder: 999,
  });
  const productIds = [];
  for (let i = 0; i < 3; i += 1) {
    const product = api('POST', '/api/admin/products', adminToken, {
      categoryId: category.id,
      name: `压测商品-${suffix}-${i}`,
      description: 'M5 商品读接口压测数据',
      imageUrl: '',
      price: 99.9,
      stock: 99999999,
    });
    api('PATCH', `/api/admin/products/${product.id}/status`, adminToken, { status: 'ON_SALE' });
    productIds.push(product.id);
  }
  // Warm up product detail/list caches before measuring.
  for (const id of productIds) {
    api('GET', `/api/products/${id}`);
  }
  api('GET', `/api/products?page=1&size=12&categoryId=${category.id}`);
  api('GET', '/api/products?page=1&size=12');
  api('GET', '/api/categories');
  return { productIds, categoryId: category.id };
}

export default function (data) {
  const roll = Math.random();
  let res;
  if (roll < 0.7) {
    const id = data.productIds[Math.floor(Math.random() * data.productIds.length)];
    res = http.get(`${BASE_URL}/api/products/${id}`, { tags: { name: 'product-detail' } });
  } else {
    const page = Math.random() < 0.5 ? 1 : 2;
    res = http.get(`${BASE_URL}/api/products?page=${page}&size=12`, { tags: { name: 'product-list' } });
  }
  check(res, {
    'status is 200': (r) => r.status === 200,
    'code is 0': (r) => r.status === 200 && r.json('code') === 0,
  });
}

export function teardown() {
  const res = http.get(`${BASE_URL}/actuator/prometheus`);
  let hit = 0;
  let miss = 0;
  for (const line of res.body.split('\n')) {
    if (!line.startsWith('flashmall_cache_requests_total')) continue;
    const value = Number(line.trim().split(/\s+/).pop());
    if (Number.isNaN(value)) continue;
    if (line.includes('result="hit"')) hit += value;
    if (line.includes('result="miss"')) miss += value;
  }
  const ratio = hit + miss > 0 ? hit / (hit + miss) : 0;
  console.log(`CACHE_HIT_RATIO=${ratio.toFixed(4)} hits=${hit} misses=${miss}`);
  return { cacheHitRatio: ratio, cacheHits: hit, cacheMisses: miss };
}

export function handleSummary(data) {
  const summary = {
    metrics: {
      http_req_duration_p50: data.metrics.http_req_duration?.values?.['p(50)'],
      http_req_duration_p95: data.metrics.http_req_duration?.values?.['p(95)'],
      http_req_duration_p99: data.metrics.http_req_duration?.values?.['p(99)'],
      http_req_failed_rate: data.metrics.http_req_failed?.values?.rate,
      http_reqs: data.metrics.http_reqs?.values?.count,
      http_reqs_rate: data.metrics.http_reqs?.values?.rate,
      dropped_iterations: data.metrics.dropped_iterations?.values?.count,
    },
  };
  return {
    stdout: `\nPRODUCT_READ_SUMMARY ${JSON.stringify(summary)}\n`,
  };
}
