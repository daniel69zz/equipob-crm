import { test, expect, Page } from '@playwright/test';

const API = '/api/segmentacion/reportes/kpis';
const PERMISOS = ['REPORTES_CONSULTAR', 'KPI_METAS_CONFIGURAR'];

async function preparar(page: Page, opciones: {
  rol?: string; permisos?: string[]; falloLimites?: boolean; falloRecalculo?: boolean; espera?: Promise<void>;
} = {}) {
  const sesion = { token: 'prueba', tipo: 'Bearer', usuario: 'admin', nombreCompleto: 'Administrador',
    rol: opciones.rol ?? 'ADMINISTRADOR_CRM', permisos: opciones.permisos ?? PERMISOS, expiraEn: '2099-01-01T00:00:00Z' };
  await page.addInitScript(s => sessionStorage.setItem('crm.sesion', JSON.stringify(s)), sesion);
  const llamadas = { limites: 0, recalculos: [] as string[], semaforos: 0 };
  await page.route('**/api/**', async route => {
    const url = new URL(route.request().url());
    if (url.pathname === '/api/auth/yo') return route.fulfill({ json: sesion });
    if (url.pathname === `${API}/recalculo`) {
      if (route.request().method() === 'GET') {
        llamadas.limites++;
        if (opciones.falloLimites && llamadas.limites === 1) return route.fulfill({ status: 503, json: {} });
        return route.fulfill({ json: { desde: '2025-11-28', hasta: '2026-11-29', sugerida: '2026-11-28' } });
      }
      const fecha = route.request().postDataJSON().fecha;
      llamadas.recalculos.push(fecha);
      if (opciones.espera) await opciones.espera;
      if (opciones.falloRecalculo && llamadas.recalculos.length === 1) {
        return route.fulfill({ status: 400, json: { mensaje: 'La fecha dejó de estar dentro del rango permitido.' } });
      }
      const cambiados = llamadas.recalculos.length === 1 ? ['K1'] : [];
      return route.fulfill({ json: { fecha, kpisCalculados: 7, kpisCambiados: cambiados.length, codigosCambiados: cambiados } });
    }
    if (url.pathname === API) {
      llamadas.semaforos++;
      return route.fulfill({ json: { desde: '2026-10-31', hasta: '2026-11-29', kpis: Array.from({ length: 7 }, (_, i) => ({
        codigo: `K${i + 1}`, nombre: `Indicador ${i + 1}`, unidad: 'PORCENTAJE', sentido: 'SUBE',
        semaforo: { color: 'VERDE', valor: llamadas.recalculos.length ? 80 : 70, fecha: '2026-11-28',
          meta: 60, umbralAlerta: 50, motivo: null },
      })) } });
    }
    if (url.pathname === `${API}/metas` || url.pathname.endsWith('/historial')) return route.fulfill({ json: [] });
    return route.fulfill({ json: { noLeidas: 0, avisos: [] } });
  });
  await page.goto('/analisis/metas-kpi');
  return llamadas;
}

test('el administrador usa los límites del negocio y ve el resultado y el semáforo actualizado', async ({ page }) => {
  const llamadas = await preparar(page);
  const fecha = page.getByLabel('Día a recalcular', { exact: true });
  await expect(fecha).toHaveValue('2026-11-28');
  await expect(fecha).toHaveAttribute('min', '2025-11-28');
  await expect(fecha).toHaveAttribute('max', '2026-11-29');
  await page.getByRole('button', { name: 'Recalcular KPIs', exact: true }).click();
  const resumen = page.getByRole('region', { name: 'Recalcular KPIs de un día', exact: true });
  await expect(resumen.getByRole('status')).toContainText('7 KPIs calculados. KPIs con cambios: 1');
  await expect(resumen.getByRole('status')).toContainText('Indicadores cambiados: K1');
  await expect(page.getByRole('article').first().locator('.valor')).toContainText('80,0');
  expect(llamadas.recalculos).toEqual(['2026-11-28']);
  expect(llamadas.semaforos).toBe(2);
});

test('las fechas futura, demasiado antigua y vacía no envían solicitudes', async ({ page }) => {
  const llamadas = await preparar(page);
  for (const fecha of ['2026-11-30', '2025-11-27', '']) {
    await page.getByLabel('Día a recalcular', { exact: true }).fill(fecha);
    await page.getByRole('button', { name: 'Recalcular KPIs', exact: true }).click();
    await expect(page.getByRole('alert')).toContainText('Indique una fecha entre');
  }
  expect(llamadas.recalculos).toEqual([]);
});

test('acepta ambos extremos y explica el resultado sin cambios al repetir', async ({ page }) => {
  const llamadas = await preparar(page);
  for (const fecha of ['2025-11-28', '2026-11-29']) {
    await page.getByLabel('Día a recalcular', { exact: true }).fill(fecha);
    await page.getByRole('button', { name: 'Recalcular KPIs', exact: true }).click();
    await expect(page.getByRole('status')).toContainText(`Recálculo del ${fecha} completado`);
  }
  await expect(page.getByRole('status')).toContainText('KPIs con cambios: 0');
  await expect(page.getByRole('status')).toContainText('Los valores ya coincidían con las fuentes');
  expect(llamadas.recalculos).toEqual(['2025-11-28', '2026-11-29']);
});

for (const rol of ['GERENTE_COMERCIAL', 'AGENTE_ATENCION']) {
  test(`el rol ${rol} no ve ni consulta el recálculo aunque tenga ambos permisos`, async ({ page }) => {
    const llamadas = await preparar(page, { rol });
    await expect(page.getByRole('heading', { name: 'Metas de los KPIs', exact: true })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Recalcular KPIs de un día', exact: true })).toHaveCount(0);
    expect(llamadas.limites).toBe(0);
    expect(llamadas.recalculos).toEqual([]);
  });
}

test('el administrador sin permiso de reportes no consulta ni ve el recálculo', async ({ page }) => {
  const llamadas = await preparar(page, { permisos: ['KPI_METAS_CONFIGURAR'] });
  await expect(page.getByRole('heading', { name: 'Metas de los KPIs', exact: true })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Recalcular KPIs de un día', exact: true })).toHaveCount(0);
  expect(llamadas.limites).toBe(0);
});

test('muestra el rechazo del servidor y permite corregir la fecha y reintentar', async ({ page }) => {
  const llamadas = await preparar(page, { falloRecalculo: true });
  await page.getByRole('button', { name: 'Recalcular KPIs', exact: true }).click();
  await expect(page.getByRole('alert')).toContainText('La fecha dejó de estar dentro del rango permitido');
  await expect(page.getByRole('button', { name: 'Recalcular KPIs', exact: true })).toBeEnabled();
  await page.getByLabel('Día a recalcular', { exact: true }).fill('2026-11-27');
  await expect(page.getByRole('alert')).toHaveCount(0);
  await page.getByRole('button', { name: 'Recalcular KPIs', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('Recálculo del 2026-11-27 completado');
  expect(llamadas.recalculos).toEqual(['2026-11-28', '2026-11-27']);
});

test('mientras calcula desactiva el formulario para evitar envíos repetidos', async ({ page }) => {
  let liberar!: () => void;
  const espera = new Promise<void>(resolver => liberar = resolver);
  const llamadas = await preparar(page, { espera });
  await page.getByRole('button', { name: 'Recalcular KPIs', exact: true }).click();
  await expect(page.getByRole('button', { name: 'Recalculando…', exact: true })).toBeDisabled();
  await expect(page.getByLabel('Día a recalcular', { exact: true })).toBeDisabled();
  liberar();
  await expect(page.getByRole('status')).toContainText('completado');
  expect(llamadas.recalculos).toHaveLength(1);
});

test('un fallo al obtener límites permite reintentar sin ofrecer un rango supuesto', async ({ page }) => {
  const llamadas = await preparar(page, { falloLimites: true });
  await expect(page.getByRole('alert')).toContainText('No se pudieron cargar las fechas disponibles');
  await expect(page.getByLabel('Día a recalcular', { exact: true })).toHaveCount(0);
  await page.getByRole('button', { name: 'Reintentar fechas disponibles', exact: true }).click();
  await expect(page.getByLabel('Día a recalcular', { exact: true })).toHaveValue('2026-11-28');
  expect(llamadas.limites).toBe(2);
});

test('el formulario cabe en móvil y conserva la selección al enviar', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await preparar(page);
  await expect(page.getByLabel('Día a recalcular', { exact: true })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBeTruthy();
  await page.getByRole('button', { name: 'Recalcular KPIs', exact: true }).click();
  await expect(page.getByRole('status')).toContainText('completado');
});
