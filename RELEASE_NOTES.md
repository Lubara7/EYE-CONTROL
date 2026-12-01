# EyeControl 1.4.0

## Русский

- Главный экран, переключатель режимов и настройки используют нативный шейдер с преломлением по краям и рассеиванием цвета, основанный на Glisse. Анимации и кнопки работают на Material 3 Expressive. На Android ниже 13 используется градиентное оформление.
- В режиме «Взгляд» нажимайте удержанием до заполнения кольца. Привязка подсвечивает ближайший доступный элемент, а свободный курсор можно включить в настройках. Время удержания настраивается.
- После нажатия переведите взгляд, чтобы следующее удержание могло сработать. Смена содержимого или окна под неподвижным курсором сама по себе больше не повторяет нажатие.
- В режиме «Голова» по умолчанию используется двойное моргание. Способ нажатия выбирается для каждого режима отдельно.

Обновление подписано прежним ключом и читает сохранённые профили калибровки. Проверка на физическом OnePlus 15R не проводилась.

## English

- The main screen, mode switch and settings use a native glass shader adapted from Glisse optics. Material 3 Expressive provides the buttons and motion. Android versions below 13 use tonal gradients.
- Eyes mode defaults to dwell. Adjust its duration or choose free pointing in Settings. Snap to items highlights nearby accessible controls.
- Dwell requires a look away after a click. A new window under the same point does not cause a second click.
- Head mode defaults to double blink. Each mode saves its own activation preference.

The update uses the existing signing key and reads saved calibration profiles. A physical OnePlus 15R was outside the test coverage.
