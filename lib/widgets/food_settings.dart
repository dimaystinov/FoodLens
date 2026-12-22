// Ultralytics 🚀 AGPL-3.0 License - https://ultralytics.com/license
import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:material_ui/material_ui.dart' show showModalBottomSheet;

Future<void> showFoodSettings(
  BuildContext context,
  Map<Object?, Object?> frame,
  void Function(String, int?) send,
) async {
  final values = Map<Object?, Object?>.of(frame);
  await showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    backgroundColor: const Color(0xff171719),
    shape: const RoundedRectangleBorder(
      borderRadius: BorderRadius.vertical(top: Radius.circular(26)),
    ),
    builder: (ctx) => StatefulBuilder(
      builder: (ctx, update) {
        Widget toggle(String title, String key) {
          return CupertinoListTile(
            title: Text(
              title,
              style: const TextStyle(
                color: CupertinoColors.white,
                fontSize: 16,
              ),
            ),
            trailing: CupertinoSwitch(
              value: values[key] != false,
              onChanged: (value) {
                update(() => values[key] = value);
                send(key, value ? 1 : 0);
              },
            ),
          );
        }

        Widget slider(
          String title,
          String key,
          int min,
          int max,
          int base,
          String unit,
        ) {
          final n = values[key] as int? ?? base;
          return Padding(
            padding: const EdgeInsets.fromLTRB(12, 10, 12, 2),
            child: Column(
              children: [
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 6),
                  child: Row(
                    children: [
                      Expanded(
                        child: Text(
                          title,
                          style: const TextStyle(
                            color: CupertinoColors.white,
                            fontSize: 16,
                          ),
                        ),
                      ),
                      Text(
                        '$n$unit',
                        style: const TextStyle(
                          color: CupertinoColors.systemGrey,
                          fontSize: 16,
                        ),
                      ),
                    ],
                  ),
                ),
                SizedBox(
                  width: double.infinity,
                  child: CupertinoSlider(
                    min: min.toDouble(),
                    max: max.toDouble(),
                    divisions: max - min,
                    value: n.toDouble(),
                    onChanged: (v) {
                      update(() => values[key] = v.round());
                      send(key, v.round());
                    },
                  ),
                ),
              ],
            ),
          );
        }

        Widget section(String name, List<Widget> children) =>
            CupertinoListSection.insetGrouped(
              backgroundColor: const Color(0xff171719),
              decoration: BoxDecoration(
                color: const Color(0xff28282b),
                borderRadius: BorderRadius.circular(13),
              ),
              header: Text(
                name,
                style: const TextStyle(color: Color(0xffa4a4ab), fontSize: 13),
              ),
              children: children,
            );
        return CupertinoTheme(
          data: const CupertinoThemeData(brightness: Brightness.dark),
          child: SafeArea(
            top: false,
            child: SizedBox(
              height: MediaQuery.sizeOf(ctx).height * .83,
              child: Column(
                children: [
                  const SizedBox(height: 10),
                  Container(
                    width: 36,
                    height: 5,
                    decoration: BoxDecoration(
                      color: const Color(0xff55555b),
                      borderRadius: BorderRadius.circular(4),
                    ),
                  ),
                  Padding(
                    padding: const EdgeInsets.only(left: 20, right: 4, top: 8),
                    child: Row(
                      children: [
                        const Expanded(
                          child: Text(
                            'Настройки',
                            style: TextStyle(
                              fontSize: 26,
                              fontWeight: FontWeight.w600,
                              letterSpacing: -.6,
                            ),
                          ),
                        ),
                        CupertinoButton(
                          onPressed: () => Navigator.pop(ctx),
                          child: const Text('Готово'),
                        ),
                      ],
                    ),
                  ),
                  Expanded(
                    child: ListView(
                      padding: EdgeInsets.zero,
                      children: [
                        section('РАСПОЗНАВАНИЕ', [
                          CupertinoListTile(
                            title: const Text('Диаметр тарелки'),
                            additionalInfo: Text("${values['diameter']} см"),
                            trailing: const CupertinoListTileChevron(),
                            onTap: () {
                              Navigator.pop(ctx);
                              send('diameter', null);
                            },
                          ),
                          toggle('Подносы · UNIMIB', 'trays'),
                          toggle('Два масштаба', 'multiScale'),
                          toggle('Находить тарелки', 'auto'),
                          toggle('Мой классификатор', 'personalEnabled'),
                        ]),
                        section('НА КАДРЕ', [
                          toggle('Контуры и маски', 'masks'),
                          toggle('Названия и масса', 'names'),
                          toggle('Уверенность', 'confidence'),
                          toggle('Скорость анализа', 'timing'),
                          slider('Заливка маски', 'alpha', 0, 95, 25, '%'),
                        ]),
                        section('УСКОРЕНИЕ YOLO', [
                          for (final option in const {
                            0: 'GPU · точный',
                            1: 'GPU · быстрый',
                            2: 'CPU · ONNX',
                          }.entries)
                            CupertinoListTile(
                              title: Text(option.value),
                              trailing: values['backend'] == option.key
                                  ? const Icon(
                                      CupertinoIcons.check_mark,
                                      color: CupertinoColors.activeBlue,
                                    )
                                  : null,
                              onTap: () {
                                Navigator.pop(ctx);
                                send('backend', option.key);
                              },
                            ),
                        ]),
                        if (values['configured'] == true) section('FIREBASE', [
                          toggle('Синхронизация', 'cloud'),
                          if (values['cloud'] != false) ...[
                            toggle('Фото при сохранении', 'photos'),
                            toggle('Статистика скорости', 'metrics'),
                          ],
                          const Padding(
                            padding: EdgeInsets.all(16),
                            child: Text(
                              'В облако попадают новые записи дневника и подтверждённая разметка. Снимки отправляются только по кнопке сохранения. Пауза сохраняет очередь на телефоне.',
                              style: TextStyle(
                                color: CupertinoColors.systemGrey,
                                fontSize: 14,
                              ),
                            ),
                          ),
                        ]),
                        section('ОБРАБОТКА', [
                          slider(
                            'Частота анализа',
                            'limitFps',
                            1,
                            20,
                            7,
                            ' кадр/с',
                          ),
                          slider('Максимум объектов', 'objects', 1, 48, 48, ''),
                        ]),
                        CupertinoButton(
                          onPressed: () {
                            send('reset', null);
                            Navigator.pop(ctx);
                          },
                          child: const Text('Сбросить настройки'),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
          ),
        );
      },
    ),
  );
}
