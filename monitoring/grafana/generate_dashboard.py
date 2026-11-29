"""Генерация JSON-описания Grafana Dashboard для системы продажи билетов.

Внимание: в пределах одной Panel все цели должны иметь РАЗНЫЕ refId
(A, B, C...), иначе Grafana отвечает ошибкой
"multiple queries using the same RefId is not allowed".
"""
import json
import os

DS = {'type': 'prometheus', 'uid': 'prometheus'}
REFS = 'ABCDEFGHIJKLMNOP'


def thresholds(color='green'):
    return {'mode': 'absolute', 'steps': [{'color': color, 'value': None}]}


def stat(pid, title, expr, x, y, w, h, color='green', desc=''):
    return {
        'id': pid,
        'type': 'stat',
        'title': title,
        'datasource': DS,
        'description': desc,
        'gridPos': {'h': h, 'w': w, 'x': x, 'y': y},
        'targets': [{'expr': expr, 'refId': 'A', 'instant': True,
                     'range': False, 'format': 'time_series'}],
        'options': {
            'colorMode': 'value',
            'graphMode': 'area',
            'justifyMode': 'auto',
            'orientation': 'auto',
            'reduceOptions': {'calcs': ['lastNotNull'], 'fields': '', 'values': False},
            'textMode': 'auto',
            'wideLayout': True,
        },
        'fieldConfig': {
            'defaults': {
                'color': {'mode': 'thresholds'},
                'mappings': [],
                'thresholds': thresholds(color),
                'unit': 'short',
                'decimals': 0,
            },
            'overrides': [],
        },
    }


def ts(pid, title, series, x, y, w, h, unit='short', desc=''):
    targets = []
    for i, (expr, legend) in enumerate(series):
        targets.append({
            'expr': expr,
            'legendFormat': legend,
            'refId': REFS[i],
            'format': 'time_series',
            'instant': False,
            'range': True,
        })
    return {
        'id': pid,
        'type': 'timeseries',
        'title': title,
        'datasource': DS,
        'description': desc,
        'gridPos': {'h': h, 'w': w, 'x': x, 'y': y},
        'targets': targets,
        'options': {
            'legend': {'calcs': ['lastNotNull'], 'displayMode': 'list',
                       'placement': 'bottom', 'showLegend': True},
            'tooltip': {'hideZeros': False, 'mode': 'multi', 'sort': 'none'},
        },
        'fieldConfig': {
            'defaults': {
                'color': {'mode': 'palette-classic'},
                'custom': {
                    'axisBorderShow': False, 'axisCenteredZero': False,
                    'axisColorMode': 'text', 'axisLabel': '', 'axisPlacement': 'auto',
                    'barAlignment': 0, 'drawStyle': 'line', 'fillOpacity': 12,
                    'gradientMode': 'none',
                    'hideFrom': {'legend': False, 'tooltip': False, 'viz': False},
                    'insertNulls': False, 'lineInterpolation': 'linear',
                    'lineWidth': 2, 'pointSize': 5,
                    'scaleDistribution': {'type': 'linear'},
                    'showPoints': 'never', 'spanNulls': False,
                    'stacking': {'group': 'A', 'mode': 'none'},
                    'thresholdsStyle': {'mode': 'off'},
                },
                'mappings': [],
                'thresholds': thresholds(),
                'unit': unit,
                'min': 0,
            },
            'overrides': [],
        },
    }


panels = [
    stat(1, 'Всего операций', 'application_operations_total', 0, 0, 5, 5, 'blue',
         desc='application_operations_total - общее количество выполненных операций'),
    stat(2, 'Успешных операций', 'application_operations_success_total', 5, 0, 5, 5, 'green',
         desc='application_operations_success_total - успешно завершённые операции'),
    stat(3, 'Ошибок', 'application_operations_error_total', 10, 0, 5, 5, 'red',
         desc='application_operations_error_total - операции, завершившиеся ошибкой'),
    stat(4, 'Продано билетов', 'application_tickets_sold_total', 15, 0, 5, 5, 'purple',
         desc='application_tickets_sold_total - индивидуальная метрика предметной области'),
    stat(5, 'Отклонено покупок', 'application_tickets_rejected_total', 20, 0, 4, 5, 'orange',
         desc='application_tickets_rejected_total - попытки купить уже занятое место'),
    ts(6, 'Операции во времени',
       [('application_operations_total', 'всего операций'),
        ('application_operations_success_total', 'успешных операций'),
        ('application_operations_error_total', 'ошибок')],
       0, 5, 12, 8,
       desc='Изменение количества операций приложения во времени'),
    ts(7, 'Продолжительность операций (секунды)',
       [('application_operations_duration_seconds_max', 'максимум'),
        ('application_operations_duration_seconds_sum / application_operations_duration_seconds_count',
         'среднее')],
       12, 5, 12, 8, unit='s',
       desc='application_operations_duration_seconds - длительность выполнения операций'),
    ts(8, 'Продажи билетов во времени',
       [('application_tickets_sold_total', 'продано билетов'),
        ('application_tickets_cancelled_total', 'отменено билетов'),
        ('application_tickets_rejected_total', 'отклонено покупок')],
       0, 13, 12, 8,
       desc='Индивидуальная метрика предметной области во времени'),
    ts(9, 'Ошибки во времени',
       [('application_operations_error_total', 'ошибок'),
        ('application_tickets_rejected_total', 'отклонено покупок')],
       12, 13, 12, 8,
       desc='Рост счётчиков ошибок при ошибочных сценариях'),
]

dashboard = {
    'annotations': {'list': []},
    'description': 'Monitoring системы продажи билетов: Micrometer -> Prometheus -> Grafana',
    'editable': True,
    'fiscalYearStartMonth': 0,
    'graphTooltip': 1,
    'id': None,
    'links': [],
    'panels': panels,
    'refresh': '5s',
    'schemaVersion': 39,
    'tags': ['ticket-system', 'monitoring', 'prometheus', 'ЛР-6'],
    'templating': {'list': []},
    'time': {'from': 'now-30m', 'to': 'now'},
    'timepicker': {},
    'timezone': 'browser',
    'title': 'Ticket System Application Monitoring',
    'uid': 'ticket-system-monitoring',
    'version': 1,
    'weekStart': '',
}

out = (r'D:\Labs_archive\IPPRPO\lab_6\ticket-system\monitoring\grafana'
       r'\dashboards\ticket-system.json')
os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, 'w', encoding='utf-8') as f:
    json.dump(dashboard, f, ensure_ascii=False, indent=2)
print('written:', out)
print('panels:', len(panels))
for p in panels:
    print(' ', p['id'], p['type'], '|', p['title'], '| refs:',
          [t['refId'] for t in p['targets']])
