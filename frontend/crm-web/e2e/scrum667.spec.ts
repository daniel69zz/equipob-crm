import { test, expect, Page } from '@playwright/test';
import { readFileSync } from 'node:fs';

const TIPOS = ['clientes', 'comercial', 'fidelizacion', 'atencion'];
const FILTRO = 'desde=2026-11-01&hasta=2026-11-10&segmento=VIP';

function datos(tipo: string, url: URL) {
  const valor = url.searchParams.get('segmento') === 'VIP' ? 50 : 80;
  const tarjeta = (codigo: string, nombre: string, unidad = 'PORCENTAJE') => ({ codigo, nombre, unidad,
    sentido: 'SUBE', valor, anterior: 40, variacion: valor - 40, variacionPorcentual: 25,
    tendencia: 'MEJORA', cantidad: 1, motivo: null });
  const base = { fecha: url.searchParams.get('hasta'), periodo: { desde: url.searchParams.get('desde'), hasta: url.searchParams.get('hasta') },
    periodoAnterior: { desde: '2026-10-22', hasta: '2026-10-31' }, disponible: true };
  switch (tipo) {
    case 'clientes': return { ...base, tarjetas: [tarjeta('ACTIVOS', 'Clientes activos', 'CLIENTES'), tarjeta('K1', 'Tasa de retención'), tarjeta('K2', 'Tasa de riesgo de abandono')],
      retencionMensual: [{ mes: '2026-11', valor, fecha: '2026-11-10' }] };
    case 'comercial': return { ...base, tarjetas: [tarjeta('K3', 'Ticket promedio', 'BOLIVIANOS')],
      categorias: [{ categoria: 'Hogar', compras: 2, monto: 100, sinCategoria: false }], clientesTop: [], comprasAnuladas: 0 };
    case 'fidelizacion': return { ...base, tarjetas: [tarjeta('K5', 'Tasa de redención')],
      meses: [{ mes: '2026-11', emitidos: 100, redimidos: 50, revertidos: 0, caducados: 0, ajustesNetos: 0 }],
      niveles: [{ nivel: 'BRONCE', clientes: 1 }], clientesConPuntos: 1, ajustes: { cantidad: 0, sumados: 0, restados: 0 } };
    default: return { ...base, tarjetas: [tarjeta('K6', 'Satisfacción (CSAT)')], carga: [{ agente: 'ana', asignado: true,
      porTipo: [{ tipo: 'CONSULTA', abiertas: 1, enProceso: 0 }], total: 1 }], reclamosPorCalificacion: 0 };
  }
}

async function preparar(page: Page, exportar = true) {
  const sesion = { token: 'prueba', tipo: 'Bearer', usuario: 'analista', nombreCompleto: 'Analista', rol: 'GERENTE_COMERCIAL',
    expiraEn: '2099-01-01T00:00:00Z', permisos: ['REPORTES_CONSULTAR', 'DASHBOARD_CLIENTES', 'DASHBOARD_COMERCIAL',
      'DASHBOARD_FIDELIZACION', 'DASHBOARD_ATENCION', ...(exportar ? ['REPORTES_EXPORTAR'] : [])] };
  await page.addInitScript(s => sessionStorage.setItem('crm.sesion', JSON.stringify(s)), sesion);
  const consultas: URL[] = [], exportaciones: URL[] = [];
  await page.route('**/api/**', async route => {
    const url = new URL(route.request().url()), path = url.pathname;
    if (path === '/api/auth/yo') return route.fulfill({ json: sesion });
    if (path.endsWith('/dashboard-filtros')) return route.fulfill({ json: { desde: '2026-11-01', hasta: '2026-11-10', segmentos: ['VIP', 'Otro'] } });
    if (path.endsWith('/kpis/K2/clientes')) return route.fulfill({ json: {
      codigo: 'K2', nombre: 'Tasa de riesgo de abandono', valor: 'Puntaje', desde: url.searchParams.get('desde'), hasta: url.searchParams.get('hasta'),
      segmento: url.searchParams.get('segmento'), segmentos: ['VIP', 'Otro'], disponible: true, total: 1, pagina: 0, tamanio: 20,
      clientes: [{ clienteId: 101, nombre: 'Ana', segmento: 'VIP', valor: 85 }], nombresDisponibles: true,
    } });
    const dashboard = /\/dashboard-(clientes|comercial|fidelizacion|atencion)(\/exportar)?$/.exec(path);
    if (dashboard) {
      if (dashboard[2]) {
        exportaciones.push(url);
        return route.fulfill({ contentType: 'application/pdf', body: '%PDF-1.4\nprueba de descarga',
          headers: { 'Content-Disposition': `attachment; filename="dashboard-${dashboard[1]}.pdf"` } });
      }
      consultas.push(url);
      return route.fulfill({ json: datos(dashboard[1], url) });
    }
    return route.fulfill({ json: { noLeidas: 0, content: [], avisos: [] } });
  });
  return { consultas, exportaciones };
}

for (const tipo of TIPOS) {
  test(`${tipo}: aplica el mismo periodo y segmento al abrir un enlace compartido y al recargar`, async ({ page }) => {
    const { consultas } = await preparar(page);
    await page.goto(`/analisis/dashboard-${tipo}?${FILTRO}`);
    await expect(page.getByLabel('Desde', { exact: true })).toHaveValue('2026-11-01');
    await expect(page.getByLabel('Hasta', { exact: true })).toHaveValue('2026-11-10');
    await expect(page.getByLabel('Segmento', { exact: true })).toHaveValue('VIP');
    await expect(page.getByRole('button', { name: 'Exportar PDF', exact: true })).toBeEnabled();
    expect(consultas.at(-1)!.searchParams.get('segmento')).toBe('VIP');
    await page.reload();
    await expect(page.getByRole('button', { name: 'Exportar PDF', exact: true })).toBeEnabled();
    expect(consultas.at(-1)!.searchParams.toString()).toBe(FILTRO);
  });

  test(`${tipo}: no consulta al aplicar un periodo invertido`, async ({ page }) => {
    const { consultas } = await preparar(page);
    await page.goto(`/analisis/dashboard-${tipo}?${FILTRO}`);
    await expect(page.getByRole('button', { name: 'Aplicar filtros', exact: true })).toBeEnabled();
    const anteriores = consultas.length;
    await page.getByLabel('Desde', { exact: true }).fill('2026-12-01');
    await page.getByRole('button', { name: 'Aplicar filtros', exact: true }).click();
    await expect(page.getByRole('alert')).toContainText('La fecha inicial no puede ser posterior');
    expect(consultas).toHaveLength(anteriores);
    expect(new URL(page.url()).searchParams.get('desde')).toBe('2026-11-01');
  });

  test(`${tipo}: descarga el PDF usando los filtros aplicados`, async ({ page }) => {
    const { exportaciones } = await preparar(page);
    await page.goto(`/analisis/dashboard-${tipo}?${FILTRO}`);
    await expect(page.getByRole('button', { name: 'Exportar PDF', exact: true })).toBeEnabled();
    const [descarga] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Exportar PDF', exact: true }).click()]);
    expect(descarga.suggestedFilename()).toBe(`dashboard-${tipo}.pdf`);
    expect(readFileSync((await descarga.path())!).subarray(0, 5).toString('ascii')).toBe('%PDF-');
    expect(exportaciones[0].searchParams.toString()).toBe(FILTRO);
  });
}

test('guarda cambios en la URL, restaura atrás y conserva el segmento en el detalle del KPI', async ({ page }) => {
  await preparar(page);
  await page.goto(`/analisis/dashboard-comercial?${FILTRO}`);
  await expect(page.getByRole('button', { name: 'Aplicar filtros', exact: true })).toBeEnabled();
  await page.getByLabel('Segmento', { exact: true }).selectOption('Otro');
  await page.getByRole('button', { name: 'Aplicar filtros', exact: true }).click();
  await expect(page).toHaveURL(/segmento=Otro/);
  await expect(page.getByRole('button', { name: 'Exportar PDF', exact: true })).toBeEnabled();
  await page.goBack();
  await expect(page.getByLabel('Segmento', { exact: true })).toHaveValue('VIP');
  await expect(page.getByRole('link', { name: 'Ver clientes', exact: true })).toHaveAttribute('href', /segmento=VIP/);
});

test('un enlace con periodo inválido no consulta ningún dashboard', async ({ page }) => {
  const { consultas } = await preparar(page);
  await page.goto('/analisis/dashboard-clientes?desde=2026-12-01&hasta=2026-11-01');
  await expect(page.getByRole('alert')).toContainText('La fecha inicial no puede ser posterior');
  expect(consultas).toHaveLength(0);
  await expect(page.getByRole('button', { name: 'Exportar PDF', exact: true })).toBeDisabled();
});

test('sin permiso de exportación permite consultar pero no ofrece la descarga', async ({ page }) => {
  const { consultas } = await preparar(page, false);
  await page.goto(`/analisis/dashboard-comercial?${FILTRO}`);
  await expect(page.getByText('Ticket promedio', { exact: true })).toBeVisible();
  expect(consultas).toHaveLength(1);
  await expect(page.getByRole('button', { name: 'Exportar PDF', exact: true })).toHaveCount(0);
});

test('el detalle de riesgo conserva fechas, segmento y población del periodo', async ({ page }) => {
  await preparar(page);
  await page.goto(`/analisis/dashboard-clientes?${FILTRO}`);
  const peticion = page.waitForRequest(r => r.url().includes('/kpis/K2/clientes'));
  await page.getByRole('button', { name: 'Ver clientes en riesgo de abandono alto', exact: true }).click();
  const parametros = new URL((await peticion).url()).searchParams;
  expect(parametros.get('desde')).toBe('2026-11-01');
  expect(parametros.get('hasta')).toBe('2026-11-10');
  expect(parametros.get('segmento')).toBe('VIP');
  expect(parametros.get('soloClientesDelPeriodo')).toBe('true');
  await expect(page.getByText('Ana', { exact: true })).toBeVisible();
});

test('el periodo inicial se guarda en la URL y los filtros caben en móvil', async ({ page }) => {
  await preparar(page);
  await page.setViewportSize({ width: 390, height: 844 });
  await page.goto('/analisis/dashboard-comercial');
  await expect(page).toHaveURL(/desde=2026-11-01&hasta=2026-11-10/);
  await expect(page.getByRole('button', { name: 'Exportar PDF', exact: true })).toBeEnabled();
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBeTruthy();
});
