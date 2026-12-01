# EyeControl 1.0

## Русский

- Локальный трекинг обеих радужек через фронтальную камеру и MediaPipe Face Landmarker, компенсация положения головы и адаптивное сглаживание курсора.
- Калибровка по движущимся точкам, профиль для положения экрана и автоматическая повторная калибровка.
- Нажатие взглядом с кольцом прогресса, выделение элементов, прокрутка, свайпы и плавающее меню с командами «Назад», «Главный экран» и «Недавние».
- Режим TikTok с настраиваемыми зонами предыдущего и следующего видео. Лайки, комментарии и воспроизведение доступны, когда распознаны элементы ленты.
- Интерфейс Jetpack Compose на русском и английском, светлая и тёмная темы, системные цвета и диагностика.
- Плитка быстрых настроек, остановка из уведомления и отключение камеры при выключении экрана.

Установите `EyeControl-v1.0.apk`, включите EyeControl в специальных возможностях Android, затем вернитесь в приложение, разрешите камеру и запустите калибровку.

Автоматические проверки не охватывают физический OnePlus 15R и установленное приложение TikTok.

## English

- Front-camera eye tracking with MediaPipe Face Landmarker, both irises, head-pose compensation, and adaptive cursor smoothing. Frame processing stays on the device.
- Moving-target calibration, profile storage by display orientation and geometry, and automatic recalibration after substantial position changes.
- Dwell taps with a progress ring, target highlighting, scrolling, four swipe directions, and a floating menu with Back, Home, and Recents.
- TikTok feed mode with configurable previous/next zones, return-to-center gating, and floating controls for like, comments, and playback when the feed and controls are identifiable.
- Jetpack Compose settings in English and Russian, system accent colors, light and dark themes, diagnostics, and processing-rate controls.
- Camera foreground notification with Stop, a Quick Settings tile and screen-off shutdown.

Install `EyeControl-v1.0.apk`, enable EyeControl under Android Accessibility, and return to the app to start tracking. Allow front camera access and follow the calibration targets with both eyes.

Hardware tracking accuracy, background behavior, and TikTok controls vary by device and app version. A physical OnePlus 15R and the original TikTok app are outside the automated test coverage.
