# FoodLens

FoodLens распознаёт еду по камере или фотографии на Android. Приложение отмечает продукты во всём кадре, находит до четырёх тарелок и оценивает вес порции, калории, белки, жиры и углеводы.

**[Скачать APK для Android 9+ · ARM64](https://github.com/dimaystinov/FoodLens/releases/latest/download/FoodLens-0.10.0-arm64.apk)** · [Релизы](https://github.com/dimaystinov/FoodLens/releases) · [Сборка и тесты](FOODLENS.md#сборка)

## Несколько тарелок в одном кадре

<table>
  <tr>
    <th width="33%">Весь кадр</th>
    <th width="34%">Выбрана тарелка № 2</th>
    <th width="33%">Камера на Pixel</th>
  </tr>
  <tr>
    <td align="center"><a href="doc/media/two-plates.jpg"><img width="245" src="doc/media/two-plates.jpg" alt="Пицца на первой тарелке и паста на второй"></a></td>
    <td align="center"><a href="doc/media/selected-plate.jpg"><img width="245" src="doc/media/selected-plate.jpg" alt="Выбрана паста, оценка порции 259 г и 409 ккал"></a></td>
    <td align="center"><a href="doc/media/foodlens-camera.jpg"><img width="245" src="doc/media/foodlens-camera.jpg" alt="Камера отметила салат на тарелке, хлеб и пирог рядом"></a></td>
  </tr>
</table>

Зелёный круг показывает, для какой тарелки рассчитаны вес и КБЖУ. В списке видны и продукты за её пределами. На третьем снимке показана персональная сборка с облачным дневником.

### Видео · 5 секунд

На записи FoodLens переключается с пиццы на пасту. Кнопка «Весь кадр» возвращает все метки.

https://github.com/user-attachments/assets/6f565ea4-f79d-4942-a293-f737f0a22703

## Как пользоваться

1. Наведите камеру сверху или откройте «Фото и демо».
2. Выберите тарелку и укажите её диаметр. Проверьте состав и вес перед сохранением в дневник. Все оценки приблизительные.
3. Исправляйте маски на снимках, дообучайте классификатор на телефоне или экспортируйте разметку YOLO.

Кнопка «Видео» записывает интерфейс, камеру с разметкой или чистое изображение. Микрофон включается по желанию. В публичной сборке дневник и фотографии хранятся на устройстве, синхронизация с Firebase отключена.

Основано на [Ultralytics YOLO Flutter](https://github.com/ultralytics/yolo-flutter-app/tree/acbeef64f3288718474d59292aa79da42c488692). [Лицензия кода AGPL-3.0](LICENSE). Демо с [UNIMIB2016](verification/unimib/README.md) предназначено только для исследований и обучения. [Условия использования](verification/unimib/copyrightnoticeUNIMIB2016.pdf).
