# EyeControl 1.1.1

## Русский

- Курсор и жесты взглядом продолжают работать после калибровки при обычном изменении позы. Успешная калибровка возобновляет управление после паузы. Сохранённый профиль также используется при небольшом изменении размеров окна в той же ориентации.
- Направление поворота головы исправлено. Поворот вправо отправляет свайп слева направо, поворот влево — справа налево.
- Для свайпа достаточно короткого поворота. Стандартный порог снижен до 12°. Чтобы повторить движение в ту же сторону, верните голову в центр и поверните снова. Незавершённый поворот больше не прерывает управление взглядом.

Подписанное обновление устанавливается поверх 1.1.0. Работа фронтальной камеры на физическом OnePlus 15R требует проверки на устройстве.

## English

- Gaze control keeps using the calibrated profile through pose changes. Completing calibration now resumes tracking if it was paused, and a matching profile can be reused after a small viewport size change.
- Horizontal head swipe directions are corrected. A quick turn triggers the swipe without a hold timer. Return to center to repeat in the same direction.
- Incomplete head turns leave gaze controls available. The default head swipe threshold is 12°.

The signed APK installs over 1.1.0. The physical OnePlus 15R is outside automated test coverage.
