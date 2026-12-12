# Contrato de integración: FerreteríaFC → Ferretería-DTE

**Versión:** 1.2  
**Estado:** contrato técnico propuesto; no habilita emisión tributaria por sí solo.  
**Alcance inicial:** boletas electrónicas afectas tipo 39. El tipo 41 y líneas exentas quedan fuera del primer flujo operativo, aunque podrán incorporarse en una versión posterior. No incluye facturas.

## 1. Responsabilidades

### FerreteríaFC

- Mantiene el registro comercial, pedido de origen, sucursal de origen, datos disponibles del receptor y fotografía histórica de las líneas vendidas.
- Conserva descripción, SKU, unidad, cantidad, precio final de venta y total de cada línea tal como se vendieron.
- Solo permite solicitar emisión cuando el pedido está pagado y el registro comercial está vigente.
- Solicita emisión y consulta el resultado con el identificador de operación DTE.
- No asigna folios tributarios ni genera, firma o transmite XML/TED.

### Ferretería-DTE

- Identifica al contribuyente emisor a partir de la credencial de integración autenticada.
- Resuelve la sucursal tributaria mediante una asociación previamente configurada entre el cliente de integración y la sucursal de FerreteríaFC.
- Valida receptor, tipo de boleta, líneas, precios y reglas tributarias.
- Recalcula neto, IVA y total; los totales enviados por FerreteríaFC son datos de contraste.
- Persiste la solicitud, administra CAF/folios, genera XML/TED, firma, transmite al SII y mantiene trazabilidad.

FerreteríaFC nunca envía RUT emisor como dato de autoridad. La API DTE no acepta RUT emisor, CAF ni folio tributario proporcionado por el consumidor.

## 2. Autenticación e identificación del emisor

Comunicación servidor a servidor mediante HTTPS y token Bearer de integración.

El token identifica un cliente de integración registrado en DTE. DTE relaciona internamente:
1. Cliente de integración autenticado.
2. Contribuyente emisor autorizado para ese cliente.
3. storeId/storeCode de FerreteríaFC con la sucursal tributaria configurada.

El request no contiene issuer, issuerRut, companyRut, cafId ni folio. Si la sucursal no está asociada, está inactiva o carece de autorización/configuración, DTE rechaza la solicitud sin asignar folio.

## 3. Operaciones HTTP

### Solicitar emisión

~~~http
POST /api/v1/boletas
Authorization: Bearer <token-de-integracion>
Idempotency-Key: ferreteriafc:commercial-invoice:125
Content-Type: application/json
~~~

La clave se construye con el ID inmutable del registro comercial de FerreteríaFC. No se usa el número visible ni un UUID nuevo por reintento.

### Consultar operación

~~~http
GET /api/v1/boletas/{dteOperationId}
Authorization: Bearer <token-de-integracion>
~~~

HTTP 202 significa que DTE persistió y recibió técnicamente la solicitud; no significa que el SII aceptó la boleta.

### Idempotencia

- Clave única dentro del cliente de integración autenticado.
- Misma clave y mismo contenido: devuelve operación existente, sin crear otro DTE ni consumir otro folio.
- Misma clave y contenido distinto: HTTP 409.
- Clave y huella de contenido se persisten atómicamente con la operación.
- Ante timeout, FerreteríaFC consulta o reintenta con la misma clave.

## 4. Solicitud v1.2

Ejemplo ilustrativo. Los identificadores son del sistema origen, no entidades tributarias DTE.

~~~json
{
  "contractVersion": "1.2",
  "source": {
    "system": "FERRETERIA_FC",
    "documentId": 125,
    "internalNumber": "FC-00000125",
    "sourceOrderId": 84,
    "sourceOrderNumber": "A0084",
    "storeId": 2,
    "storeCode": "SAN-FRANCISCO",
    "createdAt": "2026-12-12T10:30:00-03:00"
  },
  "document": {
    "type": 39,
    "priceBasis": "GROSS",
    "currency": "CLP"
  },
  "receiver": {
    "rut": null,
    "name": null,
    "businessName": null,
    "businessActivity": null,
    "address": null,
    "commune": null,
    "city": null,
    "email": null
  },
  "lines": [
    {
      "sourceLineId": 9001,
      "productId": 10,
      "sku": "TOR-001",
      "description": "Tornillo para madera",
      "quantity": 1,
      "unitCode": "UN",
      "unitName": "Unidad",
      "unitPrice": 1190,
      "taxTreatment": "AFFECTED"
    }
  ],
  "commercialTotals": {
    "totalAmount": 1190
  }
}
~~~

### Reglas de campos

| Campo | Regla |
|---|---|
| contractVersion | Obligatorio, valor 1.2. |
| source.system | Código del consumidor registrado en DTE. |
| source.documentId | ID inmutable del registro comercial FerreteríaFC. |
| source.internalNumber | Número interno visible; no es folio SII. |
| source.sourceOrderId / sourceOrderNumber | Opcionales si la venta no proviene de pedido. |
| source.storeId / storeCode | Sucursal origen; DTE la resuelve mediante mapeo autorizado. |
| source.createdAt | Fecha/hora ISO-8601 con offset; no determina por sí sola la fecha oficial de emisión. |
| document.type | Solo 39 en el flujo inicial. |
| document.priceBasis | Siempre GROSS: los precios unitarios y totales enviados incluyen IVA. |
| document.currency | Solo CLP. |
| receiver | Datos disponibles del receptor; DTE aplica las reglas vigentes del SII para determinar cuáles son obligatorios. |
| lines[].sourceLineId | Identificador estable de línea comercial. |
| lines[].productId / sku | Referencias de catálogo de FerreteríaFC. |
| lines[].description | Descripción histórica que se documentará. |
| lines[].quantity | Mayor que cero; máximo 6 decimales en el contrato. |
| lines[].unitCode / unitName | Código y nombre histórico de la unidad vendida. |
| lines[].unitPrice | Precio unitario final, IVA incluido, en CLP entero. |
| lines[].taxTreatment | Solo AFFECTED en la versión inicial. |
| commercialTotals.totalAmount | Total comercial en CLP, usado para contraste. DTE calcula los montos tributarios. |

### Reglas tributarias iniciales

- El flujo inicial genera exclusivamente boletas tipo 39 afectas.
- Todas las líneas deben venir clasificadas como AFFECTED. DTE rechazará EXEMPT o cualquier tratamiento desconocido en esta versión.
- Ferretería-DTE interpreta unitPrice como precio final con IVA incluido y separa neto e IVA según las reglas de cálculo y redondeo vigentes.
- Ejemplo: precio final $1.190 → neto $1.000 + IVA $190.
- DTE recalcula neto, IVA y total. No utiliza commercialTotals como fuente de verdad.
- No se incluyen descuentos, recargos ni impuestos adicionales en esta versión.
- Tipo 41 y mezcla de líneas afectas/exentas quedan como ampliación futura, no deben activarse en FerreteríaFC ahora.

## 5. Respuesta de recepción

~~~json
{
  "contractVersion": "1.2",
  "dteOperationId": "op_01JEXAMPLE",
  "status": "RECEIVED",
  "statusUrl": "/api/v1/boletas/op_01JEXAMPLE",
  "receivedAt": "2026-12-12T13:30:02Z"
}
~~~

HTTP 202 solo confirma recepción técnica persistida.

Estados DTE:
- RECEIVED: solicitud persistida.
- VALIDATING: validaciones en curso.
- REJECTED_VALIDATION: rechazada antes de emitir.
- PROCESSING: preparación, asignación de folio, generación/firma o envío.
- SII_PROCESSING: recibida por SII, sin resultado final.
- ACCEPTED_BY_SII: aceptación confirmada por SII.
- REJECTED_BY_SII: rechazo confirmado por SII.

La consulta incluye estado, fechas, tipo y folio cuando exista, además del código/motivo de rechazo. No se informa aceptación SII por la mera recepción de DTE.

## 6. Errores HTTP

- 400: JSON inválido o estructura incorrecta.
- 401: token ausente, inválido o expirado.
- 403: cliente sin permiso para contribuyente/sucursal.
- 409: clave idempotente reutilizada con contenido distinto.
- 422: datos incompatibles con reglas tributarias o configuración.
- 429: límite de solicitudes.
- 503: servicio temporalmente no disponible; se conserva la misma clave para reintentar.

Errores con ProblemDetail (RFC 9457), código funcional estable y sin exponer secretos.

## 7. Pago, emisión y rechazo de pedidos

El pago y la emisión son procesos separados.

- FerreteríaFC solo habilita la acción «Emitir boleta» cuando el pedido/venta está pagado, vigente y tiene datos comerciales completos.
- El primer flujo será manual mediante botón; marcar pagado no emite automáticamente.
- Al solicitar emisión, FerreteríaFC guarda la clave idempotente y pasa el estado tributario a PENDING.
- Si el pedido se rechaza antes de solicitar emisión, no se genera DTE.
- Si la solicitud está en curso o su resultado es desconocido, FerreteríaFC debe consultar/reconciliar DTE. No puede crear una nueva solicitud ni asumir que no existe boleta.
- Si el SII rechaza la boleta, se registra el rechazo y su motivo; no corresponde anular un documento que no fue aceptado.
- Si el SII ya aceptó la boleta y después se rechaza/anula comercialmente el pedido, no se borra ni cancela localmente la boleta: se requiere el proceso tributario de anulación mediante nota de crédito electrónica.
- La emisión de notas de crédito queda fuera del alcance de esta versión. FerreteríaFC debe bloquear la anulación silenciosa y dejar el caso identificado como pendiente de regularización tributaria.

Estados tributarios locales:
- NOT_SENT: nunca solicitada.
- PENDING: DTE recibió la solicitud o el resultado está pendiente.
- ACCEPTED: DTE confirmó ACCEPTED_BY_SII.
- REJECTED: rechazo confirmado; la interfaz distingue rechazo de validación y rechazo SII.

FerreteríaFC conserva dteOperationId, clave idempotente, tipo DTE, folio, fecha, último estado y motivo/código de rechazo. El registro DTE completo permanece en Ferretería-DTE.

## 8. Cambios requeridos en FerreteríaFC

El modelo actual de CommercialInvoiceItem no conserva afectación tributaria ni todos los datos históricos necesarios. Antes de integrar se requiere:

1. Guardar taxTreatment AFFECTED como fotografía histórica de cada línea en este primer flujo.
2. Guardar priceBasis GROSS en la operación/documento.
3. Guardar unidad estable (código y nombre) como fotografía histórica.
4. Asegurar identificador estable por línea.
5. Persistir dteOperationId, clave idempotente, estado tributario y folio devuelto.
6. Validar que los precios unitarios CLP sean enteros y que el total enviado coincida con el cálculo comercial.
7. Exponer la acción de emisión solo cuando el pedido esté pagado y vigente.
8. Impedir anulación comercial silenciosa si existe una boleta aceptada por SII.

La sucursal no necesita enviar ni almacenar el RUT emisor para construir el request. Su ID/código se utiliza para el mapeo autorizado en DTE.

## 9. Seguridad y trazabilidad

- HTTPS obligatorio.
- Credenciales de integración distintas de los JWT de usuarios del frontend.
- El cliente solo opera sobre contribuyentes y sucursales autorizados.
- No registrar tokens, claves privadas, CAF ni XML con datos sensibles.
- Guardar request, huella, respuesta, timestamps y correlación con acceso restringido.
- Folio asignado una sola vez y trazado; un timeout nunca habilita a consumir otro folio.

## 10. Configuración del contribuyente y pendientes

La identidad tributaria del emisor (RUT, razón social, giro y domicilios tributarios) pertenece a la configuración del contribuyente en Ferretería-DTE, no al request de FerreteríaFC.

Para desarrollo inicial se pueden suministrar valores de configuración mediante variables de entorno o un archivo externo no versionado. En el diseño multiempresa, la fuente persistente de verdad será la configuración de cada contribuyente en la base de datos DTE. Los certificados, claves privadas y secretos de integración siempre se gestionan como secretos, nunca como texto versionado.

Pendientes antes de producción:
1. Confirmar que San Francisco y Sánchez pertenecen al mismo RUT emisor o configurar contribuyentes separados.
2. Confirmar el giro y domicilios tributarios oficiales.
3. Incorporar clasificación afecta validada por el contribuyente para los productos.
4. Verificar las reglas vigentes del SII para los datos del receptor.
5. Configurar autenticación y mapeo de sucursales en DTE.

Este contrato no habilita por sí solo emisión ante el SII.
