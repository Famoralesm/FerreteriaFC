# Contrato de integración: FerreteríaFC → Ferretería-DTE

**Versión:** 1.1  
**Estado:** contrato técnico propuesto para revisión; todavía no habilita emisión tributaria.  
**Alcance:** exclusivamente boletas electrónicas tipo 39 (afecta) y tipo 41 (exenta/no afecta). No incluye facturas.

## 1. Responsabilidades

### FerreteríaFC

- Mantiene el registro comercial, el pedido de origen, la sucursal de origen, los datos del receptor y las líneas vendidas.
- Conserva una fotografía histórica de cada línea: descripción, SKU cuando exista, unidad, cantidad, precio y afectación tributaria aplicada al momento de la venta.
- Solicita la emisión y consulta el resultado usando el identificador de operación entregado por DTE.
- No asigna folios tributarios ni genera, firma o transmite XML/TED.

### Ferretería-DTE

- Identifica al contribuyente emisor a partir de la credencial de integración autenticada.
- Resuelve la sucursal tributaria mediante una asociación previamente configurada entre el cliente de integración y la sucursal de FerreteríaFC.
- Valida receptor, tipo de boleta, líneas, precios y reglas tributarias.
- Recalcula los montos; los totales enviados por FerreteríaFC son solo datos de contraste.
- Persiste la solicitud, administra CAF/folios, genera XML/TED, firma, transmite al SII y mantiene la trazabilidad.

FerreteríaFC nunca enviará un RUT emisor como dato de autoridad. La API DTE no aceptará un RUT emisor ni un folio tributario proporcionado por el consumidor.

## 2. Autenticación e identificación del emisor

La comunicación será servidor a servidor mediante HTTPS y un token de acceso de integración (Bearer), obtenido por credenciales de cliente.

El token identifica un cliente de integración registrado en DTE. La configuración interna de DTE relaciona:

1. Cliente de integración autenticado.
2. Contribuyente emisor autorizado para ese cliente.
3. Identificador de sucursal de origen (storeId y, como apoyo, storeCode) con la sucursal tributaria configurada para ese contribuyente.

El cuerpo de la solicitud no contiene un objeto issuer. En particular, no se aceptan issuerRut, companyRut, cafId ni folio.

Si la sucursal no está asociada, está inactiva o no tiene autorización/configuración para emitir el tipo solicitado, DTE rechazará la solicitud sin asignar folio.

## 3. Operación HTTP

### Solicitar emisión

~~~http
POST /api/v1/boletas
Authorization: Bearer <token-de-integracion>
Idempotency-Key: ferreteriafc:commercial-invoice:125
Content-Type: application/json
~~~

El identificador estable se construye con el ID inmutable del registro comercial de FerreteríaFC. No usar el número visible ni un UUID nuevo en cada reintento.

### Consultar operación

~~~http
GET /api/v1/boletas/{dteOperationId}
Authorization: Bearer <token-de-integracion>
~~~

La respuesta inicial será HTTP 202 cuando DTE haya persistido y aceptado técnicamente la solicitud para procesamiento. HTTP 202 no significa que el SII haya aceptado la boleta.

### Idempotencia

- La clave es única dentro del cliente de integración autenticado.
- Repetir la misma clave con el mismo contenido devuelve la operación ya creada; nunca crea otro DTE ni consume otro folio.
- Repetir la misma clave con contenido distinto responde HTTP 409.
- DTE debe persistir la clave y una huella del contenido de la solicitud en la misma transacción que crea la operación.
- Un timeout del consumidor no autoriza a generar una clave nueva: debe consultar o reintentar con la clave original.

## 4. Solicitud de emisión v1.1

Ejemplo ilustrativo. Los identificadores corresponden al sistema origen, no a entidades tributarias de DTE.

~~~json
{
  "contractVersion": "1.1",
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
      "quantity": 2,
      "unitCode": "UN",
      "unitName": "Unidad",
      "unitPrice": 1190,
      "taxTreatment": "AFFECTED"
    },
    {
      "sourceLineId": 9002,
      "productId": 11,
      "sku": "PRO-002",
      "description": "Producto exento de ejemplo",
      "quantity": 1,
      "unitCode": "UN",
      "unitName": "Unidad",
      "unitPrice": 500,
      "taxTreatment": "EXEMPT"
    }
  ],
  "commercialTotals": {
    "totalAmount": 2880
  }
}
~~~

### Definición de campos

| Campo | Regla |
|---|---|
| contractVersion | Obligatorio. Versión del contrato. |
| source.system | Código fijo del sistema consumidor registrado. |
| source.documentId | ID inmutable del registro comercial en FerreteríaFC. |
| source.internalNumber | Número visible interno; nunca es folio SII. |
| source.sourceOrderId | Opcional; ID del pedido cuando existe. |
| source.storeId | ID local de sucursal en FerreteríaFC; DTE lo resuelve mediante mapeo configurado. |
| source.storeCode | Código local estable de sucursal, usado como validación adicional del mapeo. |
| source.createdAt | Fecha/hora de origen ISO-8601 con offset. No determina la fecha oficial de emisión. |
| document.type | 39 o 41. DTE valida coherencia con las líneas. |
| document.priceBasis | GROSS si los precios incluyen IVA; NET si son valores netos. Obligatorio y explícito. |
| document.currency | En esta versión solo CLP. |
| receiver | Datos disponibles del receptor. Pueden ser nulos cuando las reglas del SII permitan una boleta sin identificación individual. DTE aplica las condiciones vigentes y no confía en una omisión que legalmente no corresponda. |
| lines[].sourceLineId | ID estable de la línea comercial, si existe. |
| lines[].productId / sku | Referencias de catálogo de FerreteríaFC; no son identificadores tributarios. |
| lines[].description | Descripción histórica que se imprimirá en el documento. |
| lines[].quantity | Mayor que cero; hasta 6 decimales en el contrato. |
| lines[].unitCode / unitName | Código y descripción de la unidad vendida. |
| lines[].unitPrice | Precio unitario en pesos chilenos enteros para esta primera versión. |
| lines[].taxTreatment | AFFECTED o EXEMPT; clasificación histórica explícita de la línea. |
| commercialTotals.totalAmount | Total comercial declarado en CLP, para contraste. DTE calcula el total tributario y rechaza diferencias fuera de la regla de redondeo acordada. |

### Reglas del tipo de documento

- Tipo 39 admite líneas afectas y exentas en la misma boleta.
- Tipo 41 solo admite líneas exentas/no afectas.
- DTE rechazará una boleta tipo 41 que contenga una línea AFFECTED.
- DTE rechazará una solicitud con precio, cantidad, descripción o tratamiento tributario inválido.
- DTE calcula neto, IVA, exento y total. No utilizará commercialTotals como fuente de verdad.
- No se incluyen descuentos ni recargos en v1.1. Se agregarán solo con reglas tributarias y comerciales definidas.

## 5. Respuesta de recepción

Ejemplo de respuesta HTTP 202:

~~~json
{
  "contractVersion": "1.1",
  "dteOperationId": "op_01JEXAMPLE",
  "status": "RECEIVED",
  "statusUrl": "/api/v1/boletas/op_01JEXAMPLE",
  "receivedAt": "2026-12-12T13:30:02Z"
}
~~~

Estados propuestos de la operación:

- RECEIVED: solicitud persistida por DTE.
- VALIDATING: validaciones tributarias y de configuración en curso.
- REJECTED_VALIDATION: rechazada antes de emitir; se informa código y detalle.
- PROCESSING: documento en preparación, asignación de folio, generación/firma o envío.
- SII_PROCESSING: recibido por SII, aún sin resultado final.
- ACCEPTED_BY_SII: aceptación confirmada por SII.
- REJECTED_BY_SII: rechazo confirmado por SII.

La respuesta de consulta incluirá el estado, fechas relevantes, tipo DTE y folio cuando ya exista, además de código/motivo de rechazo cuando corresponda. Nunca informar ACCEPTED_BY_SII solo porque DTE aceptó la solicitud.

## 6. Errores HTTP

- 400: JSON inválido o campos estructuralmente incorrectos.
- 401: token ausente, inválido o expirado.
- 403: cliente autenticado sin permiso para el contribuyente/sucursal.
- 409: clave idempotente reutilizada con contenido distinto o conflicto de operación.
- 422: solicitud válida estructuralmente, pero incompatible con reglas tributarias/configuración.
- 429: límite de solicitudes.
- 503: servicio temporalmente no disponible; el consumidor conserva la misma clave idempotente.

Los errores usarán ProblemDetail (RFC 9457), con un código funcional estable y sin filtrar secretos ni datos privados innecesarios.

## 7. Estados en FerreteríaFC

El estado comercial y el tributario se mantienen separados.

- Comercial: REGISTERED, CANCELED.
- Tributario local propuesto: NOT_SENT, PENDING, ACCEPTED, REJECTED.

Mapeo:
- NOT_SENT: aún no se solicitó emisión.
- PENDING: DTE recibió la solicitud y no hay resultado final.
- ACCEPTED: DTE confirmó ACCEPTED_BY_SII.
- REJECTED: DTE confirmó rechazo de validación o del SII; la interfaz debe distinguir el origen y mostrar el motivo.

FerreteríaFC guardará además dteOperationId, tipo DTE, folio, fecha de emisión, último estado consultado y detalle/código de rechazo. Estos datos no reemplazan el registro tributario completo que conserva DTE.

No se puede anular localmente un registro cuando la solicitud tributaria ya fue iniciada. Las anulaciones tributarias y documentos de ajuste quedan fuera de este contrato inicial.

## 8. Datos que FerreteríaFC debe incorporar antes de integrar

El modelo actual de CommercialInvoiceItem conserva descripción, cantidad, unidad, precio y total, pero no conserva afectación tributaria ni base del precio. Se requiere:

1. Clasificación tributaria por línea (AFFECTED / EXEMPT) persistida como fotografía histórica.
2. Base del precio (GROSS / NET) explícita para la operación/documento.
3. Unidad de medida estable (código y nombre) guardada como fotografía histórica.
4. Identificador estable de cada línea comercial para auditoría/reconciliación.
5. Persistencia del identificador de operación DTE y del estado tributario recibido.
6. Validación de montos CLP enteros en esta primera versión, coherente con el motor de cálculo DTE actual.

La sucursal no necesita almacenar el RUT emisor para construir el request. Su ID/código local se usa para el mapeo previamente configurado en DTE.

## 9. Seguridad y trazabilidad

- HTTPS obligatorio.
- Credenciales de integración distintas de los JWT de usuarios del frontend.
- Un cliente de integración solo puede operar sobre los contribuyentes y sucursales que DTE le haya autorizado.
- No registrar tokens, claves privadas, CAF ni XML con datos sensibles en logs.
- Guardar request original, huella, respuesta, timestamps y correlación de la operación con acceso restringido.
- La asignación de folio debe ocurrir una sola vez y quedar trazada; un timeout nunca habilita a consumir otro folio para la misma solicitud.

## 10. Decisiones pendientes de negocio

No se deben resolver por suposición:

1. Confirmar si los precios de venta actuales de FerreteríaFC son siempre valores finales con IVA incluido (GROSS) o si existen precios netos.
2. Definir qué productos se venderán como exentos/no afectos y quién autoriza esa clasificación tributaria.
3. Confirmar si las sucursales San Francisco y Sánchez operan bajo el mismo RUT emisor.
4. Confirmar si el registro comercial actual puede tener líneas con precios unitarios decimales en CLP o si se restringirá a pesos enteros para emisión de boletas v1.

Hasta cerrar esas decisiones y configurar credenciales/mapeos, FerreteríaFC mantiene el estado tributario NOT_SENT. Este contrato no habilita por sí solo la emisión ante el SII.
