#!/usr/bin/env python3
"""
Generate backend/src/main/resources/audit/trigger-columns.csv from the legacy
RESULTS audit triggers in nr-mof-db.

The 25 RESULTS_*_AR_IUD_TRG triggers decide, per table / operation / column,
whether a RESULTS_AUDIT_DETAIL row is written and with what values. The new
app writes those rows in Java (docs/migration-plan.md D10), so it needs every
rule exactly. Hand-transcribing ~1,000 IF blocks is error-prone; this parses
them. Business identifiers and gates are hand-coded in Java (one per trigger).
The three geometry triggers (OG, ATUG, SSG) are hand-coded too.

Usage: python3 -I tools/audit-spec/generate.py <path to nr-mof-db>
"""
import csv, glob, os, re, sys

GEOMETRY_TRIGGERS = {'RESULTS_OG_AR_IUD_TRG', 'RESULTS_ATUG_AR_IUD_TRG', 'RESULTS_SSG_AR_IUD_TRG'}

def norm(s):
    return ' '.join(s.split())

def sentinel(tok):
    t = tok.strip()
    if t.lower() == 'v_comp_char':
        return 'CHR254'
    if t.lower() == 'v_comp_date':
        return 'DATE:8765-04-03'
    if t.lower() == 'v_dummy_date':
        return 'DATE:1888-01-01'
    if re.fullmatch(r"'[^']*'", t):
        return 'STR:' + t[1:-1]
    if re.fullmatch(r'-?\d+', t):
        return 'NUM:' + t
    raise ValueError('unknown sentinel ' + tok)

def parse_cond(cond, col):
    c = norm(cond)
    col_re = re.escape(col)
    m = re.fullmatch(r":NEW\.%s\s*!=\s*:OLD\.%s" % (col_re, col_re), c, re.I)
    if m:
        return 'RAW', ''
    m = re.fullmatch(r"NVL\(\s*:NEW\.%s\s*,\s*(.+?)\s*\)\s*!=\s*NVL\(\s*:OLD\.%s\s*,\s*(.+?)\s*\)" % (col_re, col_re), c, re.I)
    if m:
        a, b = sentinel(m.group(1)), sentinel(m.group(2))
        assert a == b, (col, c)
        return 'NVL', a
    m = re.fullmatch(r"NVL\(\s*pkg_sil_date_conversion\.convert_to_char\(\s*:NEW\.%s\s*,\s*NULL\s*,\s*'Y'\s*\)\s*,\s*(.+?)\s*\)\s*!=\s*"
                     r"NVL\(\s*pkg_sil_date_conversion\.convert_to_char\(\s*:OLD\.%s\s*,\s*NULL\s*,\s*'Y'\s*\)\s*,\s*(.+?)\s*\)" % (col_re, col_re), c, re.I)
    if m:
        a, b = sentinel(m.group(1)), sentinel(m.group(2))
        assert a == b, (col, c)
        return 'DAY', a
    raise ValueError('unparsed condition for %s: %s' % (col, c))

def value_fn(expr, side, col):
    e = norm(expr)
    if re.fullmatch(r'NULL', e, re.I):
        return None
    if re.fullmatch(r':%s\.%s' % (side, re.escape(col)), e, re.I):
        return 'PLAIN'
    if re.fullmatch(r'sil_date_conversion\.convert_to_char_trunc_time\(\s*:%s\.%s\s*\)' % (side, re.escape(col)), e, re.I):
        return 'DATE_TRUNC_TIME'
    if re.fullmatch(r'trim_long_string\(\s*:%s\.%s\s*\)' % (side, re.escape(col)), e, re.I):
        return 'TRIM_LONG'
    raise ValueError('unparsed value for %s: %s' % (col, e))

def sections(body):
    """Split a trigger body into its UPDATING / INSERTING / DELETING branches."""
    marks = [(m.start(), m.group(1).upper()) for m in
             re.finditer(r'\b(?:ELS)?IF\s+(UPDATING|INSERTING|DELETING)\s+THEN', body, re.I)]
    out = {}
    for i, (pos, kind) in enumerate(marks):
        end = marks[i + 1][0] if i + 1 < len(marks) else len(body)
        # First occurrence wins: OPENING's trigger has a second IF UPDATING /
        # INSERTING / DELETING after the audit block, for its ILRR enqueue.
        out.setdefault(kind, body[pos:end])
    return out


COL_ASSIGN = re.compile(r"v_column_name\s*:=\s*'([A-Z0-9_]+)'\s*;", re.I)
VAL_ASSIGN = re.compile(r"v_(old|new)_value\s*:=\s*(.*?);", re.S | re.I)
NULL_TEST = re.compile(r"IF\s+v_(old|new)_value\s+IS\s+NOT\s+NULL\s+THEN", re.I)
COND = re.compile(r"\bIF\s+((?:(?!\bIF\b|\bTHEN\b).)+?)\s*THEN\s*$", re.S | re.I)

def parse_section(table, op, text, types, trigger):
    """One rule per `v_column_name := 'X'` in the branch.

    PL/SQL variables keep their last value, so when a column's block does not
    assign v_old_value / v_new_value, the previous block's value is reused.
    That carry-over is recorded (CARRY:<column>) rather than assumed NULL.
    """
    rows = []
    cols = list(COL_ASSIGN.finditer(text))
    last = {'old': (None, None), 'new': (None, None)}   # (value fn, source column)
    for i, m in enumerate(cols):
        col = m.group(1).upper()
        block = text[m.end(): cols[i + 1].start() if i + 1 < len(cols) else len(text)]
        # Stop the block at the INSERT_AUDIT_DETAIL call so trailing IFs belong to the next column.
        call = re.search(r'INSERT_AUDIT_DETAIL', block, re.I)
        head = block[:call.start()] if call else block
        assigned = {}
        for vm in VAL_ASSIGN.finditer(head):
            side = vm.group(1).lower()
            assigned[side] = value_fn(vm.group(2), side.upper(), col)
        vals = {}
        for side in ('old', 'new'):
            if side in assigned:
                vals[side] = assigned[side] or ''
                last[side] = (assigned[side], col)
            elif last[side][0] is None:
                vals[side] = ''          # never assigned in this branch: NULL
            else:
                vals[side] = 'CARRY:' + last[side][1]
        if op == 'U':
            before = text[: m.start()]
            cm = COND.search(before)
            if not cm:
                raise ValueError('no condition for %s.%s' % (table, col))
            kind, sent = parse_cond(cm.group(1), col)
        else:
            nt = NULL_TEST.search(head)
            if not nt:
                raise ValueError('no null test for %s %s.%s' % (op, table, col))
            kind, sent = 'NOT_NULL', nt.group(1).upper()
        rows.append([table, op, col, types.get(col, ''), kind, sent, vals['old'], vals['new'], trigger])
    return rows

def table_types(mofdb, table):
    """Column -> Oracle type, from the CREATE TABLE plus any later ALTER ... ADD (RUPD files)."""
    files = sorted(glob.glob(os.path.join(mofdb, 'scripts/THE/TABLES', '*__%s.sql' % table)) +
                   glob.glob(os.path.join(mofdb, 'scripts/THE/TABLES', '*__RUPD__%s.sql' % table)))
    types = {}
    col = re.compile(r'^\s*,?\s*"?([A-Z][A-Z0-9_]*)"?\s+(VARCHAR2|NUMBER|DATE|CHAR|CLOB|BLOB|TIMESTAMP|SDO_GEOMETRY|"MDSYS"\."SDO_GEOMETRY"|MDSYS\.SDO_GEOMETRY|INTEGER|FLOAT)\b', re.I | re.M)
    for f in files:
        s = open(f, encoding='latin-1').read()
        for m in col.finditer(s):
            name = m.group(1).upper()
            if name in ('CREATE', 'ALTER', 'ADD', 'CONSTRAINT', 'PRIMARY'):
                continue
            t = m.group(2).upper().replace('"', '')
            types[name] = 'SDO_GEOMETRY' if 'SDO_GEOMETRY' in t else t
    return types

def main(mofdb):
    rows = []
    trig_dir = os.path.join(mofdb, 'scripts/THE/TRIGGERS')
    for f in sorted(glob.glob(os.path.join(trig_dir, '*__RESULTS_*_AR_IUD_TRG.sql'))):
        name = re.search(r'__(RESULTS_\w+_AR_IUD_TRG)\.sql$', f).group(1)
        if name in GEOMETRY_TRIGGERS:
            continue
        body = open(f, encoding='latin-1').read()
        table = re.search(r"v_table_name\s*:=\s*'([A-Z0-9_]+)'", body).group(1)
        types = table_types(mofdb, table)
        sec = sections(body)
        for op, key in (('U', 'UPDATING'), ('I', 'INSERTING'), ('D', 'DELETING')):
            rows.extend(parse_section(table, op, sec[key], types, name))
    out = os.path.join(os.path.dirname(__file__), '../../backend/src/main/resources/audit/trigger-columns.csv')
    os.makedirs(os.path.dirname(out), exist_ok=True)
    with open(out, 'w', newline='') as fh:
        fh.write('# Generated by tools/audit-spec/generate.py from nr-mof-db RESULTS_*_AR_IUD_TRG. Do not edit.\n')
        w = csv.writer(fh, lineterminator='\n')
        w.writerow(['table', 'op', 'column', 'type', 'compare', 'sentinel', 'old_value', 'new_value', 'trigger'])
        w.writerows(rows)
    print('%d rules written to %s' % (len(rows), os.path.normpath(out)))

if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else '../nr-mof-db')
