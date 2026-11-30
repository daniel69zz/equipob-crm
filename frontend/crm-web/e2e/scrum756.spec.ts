import { test, expect, Page } from '@playwright/test';

const API = '/api/segmentacion/reportes/kpis';
const nombres = ['Retención', 'Riesgo de abandono', 'Ticket promedio', 'Valor por cliente', 'Redención', 'CSAT', 'Resolución'];
const colores = ['VERDE', 'ROJO', 'AMARILLO', 'GRIS', 'ROJO', 'GRIS', 'VERDE'];
const valores = [75, 30, 350, 500, 0, null, 12];

async function preparar(page: Page, permisos = ['REPORTES_CONSULTAR'], fallar = false) {
  const sesion = { token: 'prueba', tipo: 'Bearer', usuario: 'gerente', nombreCompleto: 'Gerente', rol: 'GERENTE_COMERCIAL',
    expiraEn: '2099-01-01T00:00:00Z', permisos };
  await page.addInitScript(s => sessionStorage.setItem('crm.sesion', JSON.stringify(s)), sesion);
  let consultas = 0;
  await page.route('**/api/**', async route => {
    const url = new URL(route.request().url());
    if (url.pathname === '/api/auth/yo') return route.fulfill({ json: sesion });
    if (url.pathname === API) {
      consultas++;
      if (fallar && consultas === 1) return route.fulfill({ status: 503, json: {} });
      return route.fulfill({ json: { desde: '2026-11-01', hasta: '2026-11-30', kpis: nombres.map((nombre, i) => ({
        codigo: `K${i + 1}`, nombre, unidad: i === 2 || i === 3 ? 'BOLIVIANOS' : i === 6 ? 'HORAS' : 'PORCENTAJE',
        sentido: i === 1 || i === 6 ? 'BAJA' : 'SUBE',
        semaforo: { color: colores[i], valor: valores[i], fecha: i === 5 ? null : '2026-11-30',
          meta: i === 3 ? null : 70, umbralAlerta: i === 3 ? null : 50,
          motivo: i === 3 ? 'SIN_META' : i === 5 ? 'SIN_DATOS' : null },
      })) } });
    }
    if (/\/kpis\/K\d\/clientes$/.test(url.pathname)) return route.fulfill({ json: {
      codigo: 'K2', nombre: 'Riesgo de abandono', valor: 'Puntaje', desde: '2026-11-01', hasta: '2026-11-30',
      segmento: null, segmentos: [], disponible: true, total: 0, pagina: 0, tamanio: 20, clientes: [], nombresDisponibles: true,
    } });
    if (url.pathname === '/api/comportamiento/eventos') return route.fulfill({ json: {
      total: 0, resumen: { PROCESADO: 0, DESCARTADO: 0, FALLIDO: 0, EN_ESPERA: 0 }, eventos: [],
    } });
    return route.fulfill({ json: { noLeidas: 0, content: [], avisos: [] } });
  });
  return () => consultas;
}

test('muestra los siete KPIs, sus colores y valores, incluido cero y los estados grises', async ({ page }) => {
  await preparar(page);
  await page.goto('/');
  const resumen = page.getByRole('region', { name: 'Resumen de KPIs', exact: true });
  await expect(resumen.getByRole('article')).toHaveCount(7);
  for (let i = 0; i < 7; i++) {
    await expect(resumen.getByRole('article', { name: `K${i + 1} ${nombres[i]}`, exact: true })).toHaveClass(new RegExp(`semaforo-${colores[i]}`));
  }
  await expect(resumen.getByRole('article', { name: 'K5 Redención', exact: true }).locator('.valor')).toContainText('0,0');
  await expect(resumen.getByRole('article', { name: 'K4 Valor por cliente', exact: true })).toContainText('Sin meta configurada');
  await expect(resumen.getByRole('article', { name: 'K6 CSAT', exact: true })).toContainText('Sin datos en el periodo');
});

test('la tarjeta roja completa abre el detalle de clientes del KPI con el periodo', async ({ page }) => {
  await preparar(page);
  await page.goto('/');
  const tarjeta = page.getByRole('link', { name: 'Ver clientes de K2 Riesgo de abandono', exact: true });
  await expect(tarjeta).toHaveAttribute('href', '/analisis/kpis/K2/clientes?desde=2026-11-01&hasta=2026-11-30');
  await tarjeta.focus();
  await page.keyboard.press('Enter');
  await expect(page).toHaveURL(/\/analisis\/kpis\/K2\/clientes\?desde=2026-11-01&hasta=2026-11-30/);
});

test('sin permiso de reportes no muestra el resumen ni consulta los KPIs, y conserva los eventos', async ({ page }) => {
  const consultas = await preparar(page, ['EVENTOS_REPROCESAR']);
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Eventos de Marketplace y Ventas', exact: true })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Resumen de KPIs', exact: true })).toHaveCount(0);
  expect(consultas()).toBe(0);
});

test('un fallo permite reintentar y no impide usar los demás módulos', async ({ page }) => {
  const consultas = await preparar(page, ['REPORTES_CONSULTAR'], true);
  await page.goto('/');
  await expect(page.getByRole('alert')).toContainText('No se pudo cargar el resumen');
  await expect(page.getByRole('heading', { name: 'Módulos', exact: true })).toBeVisible();
  await page.getByRole('button', { name: 'Reintentar resumen de KPIs', exact: true }).click();
  await expect(page.getByRole('article')).toHaveCount(7);
  expect(consultas()).toBe(2);
});

test('las tarjetas caben en una pantalla móvil', async ({ page }) => {
  await preparar(page);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/');
  await expect(page.getByRole('article')).toHaveCount(7);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
});
