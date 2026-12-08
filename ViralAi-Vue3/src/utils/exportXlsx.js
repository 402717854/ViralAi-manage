/**
 * 纯前端多工作表 xlsx 导出（零第三方依赖）
 *
 * 说明：项目未引入 SheetJS / ExcelJS，看板类页面的导出需求只有三点——
 * 多 sheet、金额数字保精度（不能用字符串，否则没法在 Excel 里继续算）、表头可读。
 * 这里按 OOXML（ECMA-376）规范直接拼 xlsx 包，ZIP 采用 store 模式（不压缩），
 * 避免为一次导出新增体积上百 KB 的依赖。
 *
 * 用法：
 *   exportXlsx({
 *     fileName: '渠道对账看板_2026-11_CNY_20261203.xlsx',
 *     sheets: [
 *       {
 *         name: '概览',
 *         columns: [
 *           { title: '指标', key: 'label', width: 22 },
 *           { title: '数值', key: 'value', type: 'money' }
 *         ],
 *         rows: [{ label: '应收总额', value: 1234.5 }]
 *       }
 *     ]
 *   })
 *
 * 列类型（type，缺省 text）：
 *   money -> #,##0.00000000（与页面金额 8 位小数口径一致）
 *   rate  -> 0.00（Excel 里是裸数字，表头需自标「(%)」）
 *   int   -> #,##0
 *   text  -> 文本（inlineStr）
 */

const XLSX_MIME = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'

/** 单元格样式索引，与 styles.xml 的 cellXfs 顺序一一对应 */
const STYLE = { text: 0, header: 1, money: 2, rate: 3, int: 4 }

const CRC_TABLE = (() => {
  const table = new Uint32Array(256)
  for (let i = 0; i < 256; i++) {
    let c = i
    for (let k = 0; k < 8; k++) {
      c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1
    }
    table[i] = c >>> 0
  }
  return table
})()

function crc32(bytes) {
  let crc = 0xffffffff
  for (let i = 0; i < bytes.length; i++) {
    crc = CRC_TABLE[(crc ^ bytes[i]) & 0xff] ^ (crc >>> 8)
  }
  return (crc ^ 0xffffffff) >>> 0
}

const encoder = new TextEncoder()

function utf8(str) {
  return encoder.encode(str)
}

/** 0 -> A，25 -> Z，26 -> AA */
function colName(index) {
  let name = ''
  let n = index + 1
  while (n > 0) {
    const mod = (n - 1) % 26
    name = String.fromCharCode(65 + mod) + name
    n = Math.floor((n - 1) / 26)
  }
  return name
}

/** XML 转义 + 剔除非法控制字符（Excel 遇到会直接判定文件损坏） */
function escapeXml(value) {
  return String(value)
    // eslint-disable-next-line no-control-regex
    .replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/g, '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;')
}

/** sheet 名非法字符与长度限制（Excel 硬约束） */
function safeSheetName(name, index, used) {
  let base = String(name || `Sheet${index + 1}`)
    // eslint-disable-next-line no-useless-escape
    .replace(/[\\\/\?\*\[\]:]/g, ' ')
    .trim()
    .slice(0, 31)
  if (!base) {
    base = `Sheet${index + 1}`
  }
  let candidate = base
  let suffix = 2
  while (used.has(candidate)) {
    const tag = `(${suffix++})`
    candidate = base.slice(0, 31 - tag.length) + tag
  }
  used.add(candidate)
  return candidate
}

/**
 * 单元格序列化。null / undefined / 空字符串一律留空，避免导出出现 "null" 字样。
 * 数值型按 type 走对应样式；非数字（含 "1,234.00" 这类字符串）退化为文本，不猜。
 *
 * 支持单元格级类型覆盖：传入 { value, type } 时以对象内的 type 为准，
 * 用于「同一列里既有金额又有文本」的概览表。
 */
function cellXml(ref, value, type) {
  let cellType = type
  let cellValue = value
  if (cellValue !== null && typeof cellValue === 'object' && Object.prototype.hasOwnProperty.call(cellValue, 'value')) {
    cellType = cellValue.type || type
    cellValue = cellValue.value
  }
  if (cellValue === null || cellValue === undefined || cellValue === '') {
    return ''
  }
  if (cellType === 'money' || cellType === 'rate' || cellType === 'int') {
    const num = typeof cellValue === 'number' ? cellValue : Number(String(cellValue).replace(/,/g, ''))
    if (Number.isFinite(num)) {
      return `<c r="${ref}" s="${STYLE[cellType]}"><v>${num}</v></c>`
    }
  }
  return `<c r="${ref}" s="${STYLE.text}" t="inlineStr"><is><t xml:space="preserve">${escapeXml(cellValue)}</t></is></c>`
}

function sheetXml(sheet, index) {
  const columns = sheet.columns || []
  const rows = sheet.rows || []

  const parts = []
  parts.push('<?xml version="1.0" encoding="UTF-8" standalone="yes"?>')
  parts.push('<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">')
  // 冻结首行：财务导出几乎必然要在 Excel 里滚动核对，表头必须常驻
  parts.push(
    `<sheetViews><sheetView${index === 0 ? ' tabSelected="1"' : ''} workbookViewId="0">` +
      '<pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/>' +
      '</sheetView></sheetViews>'
  )
  parts.push('<sheetFormatPr defaultRowHeight="15"/>')

  if (columns.length) {
    // 列宽需要逐列声明，min/max 用同一序号
    const colXml = columns.map((col, i) => `<col min="${i + 1}" max="${i + 1}" width="${col.width || 14}" customWidth="1"/>`).join('')
    parts.push(`<cols>${colXml}</cols>`)
  }

  parts.push('<sheetData>')
  if (columns.length) {
    const headerCells = columns
      .map((col, i) => `<c r="${colName(i)}1" s="${STYLE.header}" t="inlineStr"><is><t>${escapeXml(col.title)}</t></is></c>`)
      .join('')
    parts.push(`<row r="1" ht="24" customHeight="1">${headerCells}</row>`)
  }

  rows.forEach((row, rowIndex) => {
    const r = rowIndex + 2
    const cells = columns
      .map((col, i) => {
        const value = Array.isArray(row) ? row[i] : row[col.key]
        return cellXml(`${colName(i)}${r}`, value, col.type)
      })
      .join('')
    parts.push(`<row r="${r}">${cells}</row>`)
  })
  parts.push('</sheetData>')
  parts.push('</worksheet>')
  return parts.join('')
}

function stylesXml() {
  return (
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
    '<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">' +
    '<numFmts count="2">' +
    '<numFmt numFmtId="164" formatCode="#,##0.00000000"/>' +
    '<numFmt numFmtId="165" formatCode="0.00"/>' +
    '</numFmts>' +
    '<fonts count="2">' +
    '<font><sz val="11"/><name val="Microsoft YaHei"/><family val="2"/></font>' +
    '<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Microsoft YaHei"/><family val="2"/></font>' +
    '</fonts>' +
    '<fills count="3">' +
    '<fill><patternFill patternType="none"/></fill>' +
    '<fill><patternFill patternType="gray125"/></fill>' +
    '<fill><patternFill patternType="solid"><fgColor rgb="FF409EFF"/><bgColor indexed="64"/></patternFill></fill>' +
    '</fills>' +
    '<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>' +
    '<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>' +
    '<cellXfs count="5">' +
    '<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>' +
    '<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1">' +
    '<alignment horizontal="center" vertical="center"/></xf>' +
    '<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>' +
    '<xf numFmtId="165" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>' +
    '<xf numFmtId="3" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>' +
    '</cellXfs>' +
    '<cellStyles count="1"><cellStyle name="常规" xfId="0" builtinId="0"/></cellStyles>' +
    '</styleSheet>'
  )
}

function workbookXml(names) {
  const sheetTags = names
    .map((name, i) => `<sheet name="${escapeXml(name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>`)
    .join('')
  return (
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
    '<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" ' +
    'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">' +
    `<sheets>${sheetTags}</sheets>` +
    '<calcPr calcId="191029"/>' +
    '</workbook>'
  )
}

function workbookRelsXml(count) {
  const rels = []
  for (let i = 0; i < count; i++) {
    rels.push(
      `<Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" ` +
        `Target="worksheets/sheet${i + 1}.xml"/>`
    )
  }
  rels.push(
    `<Relationship Id="rId${count + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>`
  )
  return (
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
    '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">' +
    rels.join('') +
    '</Relationships>'
  )
}

function contentTypesXml(count) {
  const overrides = []
  for (let i = 0; i < count; i++) {
    overrides.push(
      `<Override PartName="/xl/worksheets/sheet${i + 1}.xml" ` +
        'ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>'
    )
  }
  return (
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
    '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">' +
    '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>' +
    '<Default Extension="xml" ContentType="application/xml"/>' +
    '<Override PartName="/xl/workbook.xml" ' +
    'ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>' +
    overrides.join('') +
    '<Override PartName="/xl/styles.xml" ' +
    'ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>' +
    '</Types>'
  )
}

const ROOT_RELS =
  '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>' +
  '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">' +
  '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" ' +
  'Target="xl/workbook.xml"/>' +
  '</Relationships>'

function buildZip(files) {
  const entries = files.map(file => {
    const nameBytes = utf8(file.name)
    const data = typeof file.data === 'string' ? utf8(file.data) : file.data
    return { nameBytes, data, crc: crc32(data) }
  })

  const now = new Date()
  const dosTime = ((now.getHours() & 0x1f) << 11) | ((now.getMinutes() & 0x3f) << 5) | ((now.getSeconds() & 0x3f) >> 1)
  const dosDate =
    (((now.getFullYear() - 1980) & 0x7f) << 9) | (((now.getMonth() + 1) & 0x0f) << 5) | (now.getDate() & 0x1f)

  let localSize = 0
  let centralDirSize = 0
  entries.forEach(entry => {
    localSize += 30 + entry.nameBytes.length + entry.data.length
    centralDirSize += 46 + entry.nameBytes.length
  })

  const out = new Uint8Array(localSize + centralDirSize + 22)
  const view = new DataView(out.buffer)
  const localOffsets = []
  let offset = 0

  entries.forEach(entry => {
    localOffsets.push(offset)
    view.setUint32(offset, 0x04034b50, true)
    offset += 4
    view.setUint16(offset, 20, true)
    offset += 2
    view.setUint16(offset, 0x0800, true) // 文件名 UTF-8
    offset += 2
    view.setUint16(offset, 0, true) // store
    offset += 2
    view.setUint16(offset, dosTime, true)
    offset += 2
    view.setUint16(offset, dosDate, true)
    offset += 2
    view.setUint32(offset, entry.crc, true)
    offset += 4
    view.setUint32(offset, entry.data.length, true)
    offset += 4
    view.setUint32(offset, entry.data.length, true)
    offset += 4
    view.setUint16(offset, entry.nameBytes.length, true)
    offset += 2
    view.setUint16(offset, 0, true)
    offset += 2
    out.set(entry.nameBytes, offset)
    offset += entry.nameBytes.length
    out.set(entry.data, offset)
    offset += entry.data.length
  })

  const centralStart = offset
  entries.forEach((entry, i) => {
    view.setUint32(offset, 0x02014b50, true)
    offset += 4
    view.setUint16(offset, 20, true)
    offset += 2
    view.setUint16(offset, 20, true)
    offset += 2
    view.setUint16(offset, 0x0800, true)
    offset += 2
    view.setUint16(offset, 0, true)
    offset += 2
    view.setUint16(offset, dosTime, true)
    offset += 2
    view.setUint16(offset, dosDate, true)
    offset += 2
    view.setUint32(offset, entry.crc, true)
    offset += 4
    view.setUint32(offset, entry.data.length, true)
    offset += 4
    view.setUint32(offset, entry.data.length, true)
    offset += 4
    view.setUint16(offset, entry.nameBytes.length, true)
    offset += 2
    view.setUint16(offset, 0, true) // extra
    offset += 2
    view.setUint16(offset, 0, true) // comment
    offset += 2
    view.setUint16(offset, 0, true) // disk
    offset += 2
    view.setUint16(offset, 0, true) // internal attrs
    offset += 2
    view.setUint32(offset, 0, true) // external attrs
    offset += 4
    view.setUint32(offset, localOffsets[i], true)
    offset += 4
    out.set(entry.nameBytes, offset)
    offset += entry.nameBytes.length
  })

  const centralSize = offset - centralStart
  view.setUint32(offset, 0x06054b50, true)
  offset += 4
  view.setUint16(offset, 0, true)
  offset += 2
  view.setUint16(offset, 0, true)
  offset += 2
  view.setUint16(offset, entries.length, true)
  offset += 2
  view.setUint16(offset, entries.length, true)
  offset += 2
  view.setUint32(offset, centralSize, true)
  offset += 4
  view.setUint32(offset, centralStart, true)
  offset += 4
  view.setUint16(offset, 0, true)
  offset += 2
  return out
}

/**
 * 生成 xlsx 二进制内容（便于单测 / 自行触发下载）
 * @param {Array} sheets 工作表定义
 * @returns {Uint8Array}
 */
export function buildXlsx(sheets) {
  const list = (sheets || []).filter(Boolean)
  if (!list.length) {
    throw new Error('导出失败：没有可写入的工作表')
  }
  const used = new Set()
  const names = list.map((sheet, i) => safeSheetName(sheet.name, i, used))

  const files = [
    { name: '[Content_Types].xml', data: contentTypesXml(list.length) },
    { name: '_rels/.rels', data: ROOT_RELS },
    { name: 'xl/workbook.xml', data: workbookXml(names) },
    { name: 'xl/_rels/workbook.xml.rels', data: workbookRelsXml(list.length) },
    { name: 'xl/styles.xml', data: stylesXml() }
  ]
  list.forEach((sheet, i) => {
    files.push({ name: `xl/worksheets/sheet${i + 1}.xml`, data: sheetXml(sheet, i) })
  })
  return buildZip(files)
}

/**
 * 生成并下载 xlsx
 * @param {{ fileName: string, sheets: Array }} options
 */
export async function exportXlsx({ fileName, sheets }) {
  const { saveAs } = await import('file-saver')
  const bytes = buildXlsx(sheets)
  const blob = new Blob([bytes], { type: XLSX_MIME })
  saveAs(blob, fileName)
  return bytes.length
}
