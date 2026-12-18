"""Генерация JSON-описания Grafana Dashboard для системы продажи билетов.

ЛР №6: базовые показатели Micrometer -> Prometheus -> Grafana.
ЛР №9: добавлены панели надёжности - ошибки приложения, отказы уведомлений и
соотношение успешных и неуспешных операций.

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


def stat(pid, title, expr, x, y, w, h, color='green', desc='',
         unit='short', decimals=0):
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
                'unit': unit,
                'decimals': decimals,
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
    stat(1, 'Всего операций', 'application_operations_total', 0, 0, 4, 5, 'blue',
         desc='application_operations_total - общее количество выполненных операций'),
    stat(2, 'Успешных операций', 'application_operations_success_total', 4, 0, 4, 5, 'green',
         desc='application_operations_success_total - успешно завершённые операции'),
    stat(3, 'Неуспешных операций', 'application_operations_error_total', 8, 0, 4, 5, 'red',
         desc='application_operations_error_total - операции, завершившиеся ошибкой'),
    stat(4, 'Ошибок приложения', 'application_errors_total', 12, 0, 4, 5, 'orange',
         desc='application_errors_total - все обнаруженные ошибки, включая сбои уведомлений'),
    stat(5, 'Продано билетов', 'application_tickets_sold_total', 16, 0, 4, 5, 'purple',
         desc='application_tickets_sold_total - индивидуальная метрика предметной области'),
    stat(6, 'Отклонено покупок', 'application_tickets_rejected_total', 20, 0, 4, 5, 'orange',
         desc='application_tickets_rejected_total - отклонённые попытки покупки'),
    stat(7, 'Отказов уведомлений', 'application_notifications_failed_total', 0, 5, 4, 5,
         'red', desc='application_notifications_failed_total - ошибки дополнительной операции уведомления'),
    stat(8, 'Доля успешных операций',
         'application_operations_success_total / '
         '(application_operations_success_total + application_operations_error_total)',
         4, 5, 8, 5, 'green',
         desc='Соотношение успешных и неуспешных операций', unit='percentunit',
         decimals=1),
    ts(9, 'Операции во времени',
       [('application_operations_total', 'всего операций'),
        ('application_operations_success_total', 'успешных операций'),
        ('application_operations_error_total', 'неуспешных операций')],
       0, 10, 12, 8,
       desc='Изменение количества операций приложения во времени'),
    ts(10, 'Продолжительность операций (секунды)',
       [('application_operations_duration_seconds_max', 'максимум'),
        ('application_operations_duration_seconds_sum / application_operations_duration_seconds_count',
         'среднее')],
       12, 10, 12, 8, unit='s',
       desc='application_operations_duration_seconds - длительность выполнения операций'),
    ts(11, 'Продажи билетов во времени',
       [('application_tickets_sold_total', 'продано билетов'),
        ('application_tickets_cancelled_total', 'отменено билетов'),
        ('application_tickets_rejected_total', 'отклонено покупок')],
       0, 18, 12, 8,
       desc='Индивидуальная метрика предметной области во времени'),
    ts(12, 'Ошибки и отказы во времени (ЛР №9)',
       [('application_errors_total', 'ошибок приложения'),
        ('application_operations_error_total', 'неуспешных операций'),
        ('application_tickets_rejected_total', 'отклонено покупок'),
        ('application_notifications_failed_total', 'отказов уведомлений')],
       12, 18, 12, 8,
       desc='Рост счётчиков ошибок, отказов и сбоев зависимостей'),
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
    'tags': ['ticket-system', 'monitoring', 'prometheus', 'reliability', 'ЛР-9'],
    'templating': {'list': []},
    'time': {'from': 'now-30m', 'to': 'now'},
    'timepicker': {},
    'timezone': 'browser',
    'title': 'Ticket System Application Monitoring',
    'uid': 'ticket-system-monitoring',
    'version': 1,
    'weekStart': '',
}

out = (r'D:\Labs_archive\IPPRPO\lab_9\ticket-system\monitoring\grafana'
       r'\dashboards\ticket-system.json')
os.makedirs(os.path.dirname(out), exist_ok=True)
with open(out, 'w', encoding='utf-8') as f:
    json.dump(dashboard, f, ensure_ascii=False, indent=2)
print('written:', out)
print('panels:', len(panels))
for p in panels:
    print(' ', p['id'], p['type'], '|', p['title'], '| refs:',
          [t['refId'] for t in p['targets']])
