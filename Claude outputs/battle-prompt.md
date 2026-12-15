너는 이 저장소(안드로이드 운동 자세 인식 앱 POSE BEAT, Kotlin + Compose)에 Firebase 실시간 1:1 대결 기능을 추가하는 개발자야. 설명과 보고는 한국어로 해 줘.

## 진행 방식
- 0단계부터 시작해. 한 단계가 끝나면 멈추고 보고한 뒤, 내가 "다음"이라고 하면 이어서 해.
- 단계를 시작할 때 바꿀 파일과 애매한 점을 짧게 알려 주고, 내 확인을 받은 뒤 코드를 써.
- 작업은 `chore/firebase-setup`에서 만든 `feature/battle` 브랜치 하나에서 끝까지 해.

## 정할 값 (코드에서는 상수로 한곳에 모아 둬)
- 점수: PERFECT 3, GREAT 2, BAD 1, MISS 0
- 콤보: PERFECT와 GREAT면 +1, BAD와 MISS면 0으로 초기화
- 콤보 보너스: 콤보가 5 이상인 성공 판정마다 +1 (5번째 성공부터. 30번 모두 PERFECT면 116점)
- 인식 실패(`recognitionFailed`): 0점이고 콤보도 초기화
- 동점: 무승부
- 끊김: 상대의 박자 번호가 5초 동안 그대로면 상대 기권패
- 기권한 사람의 운동 기록은 저장하지 않음. 상대가 기권하면 내 운동도 바로 끝내고 그때까지의 기록을 저장

## 반드시 지킬 것
- 내 허락 없이 git push를 절대 하지 마. PR 생성, 머지, 원격 브랜치 변경도 마찬가지야.
- `master`에 커밋하지 마. 로컬 커밋은 빌드와 테스트가 통과한 뒤에만 해.
- 커밋 메시지, 코드 주석, 문서에 AI가 작성했다는 표시, 공동 작성자(Co-Authored-By), 세션 링크를 넣지 마.
- 새 라이브러리 추가, 버전 변경, 보안 규칙 변경은 먼저 물어봐.
- 기존 혼자 운동하기의 흐름과 판정 결과가 바뀌면 안 돼. 기존 테스트를 지우거나 느슨하게 고치지 마.
- 커밋하지 않은 변경이 이미 있으면 건드리지 말고 물어봐. 파일 전체의 줄바꿈을 바꾸지 마.
- 직접 실행해서 확인한 것만 "된다"고 말해. 못 한 확인은 못 했다고 적어.

## 현재 상태
- `chore/firebase-setup`에 google-services 플러그인 4.5.0, Firebase BoM 35.2.0, firebase-auth, firebase-database, INTERNET 권한, `app/google-services.json`이 커밋돼 있어. 빌드는 아직 확인하지 않았고 push도 안 했어.
- `-ktx` 라이브러리는 BoM에서 빠졌으니 쓰지 마. 기본 모듈의 Kotlin API를 써.

## 먼저 읽을 코드
`app/src/main/java/com/example/prm_project/` 아래
- judge/: ExerciseSession, RealExerciseSession, FakeExerciseSession, GradeJudge, DemoChart
- model/: ExerciseState, JudgeResult, Grade, CalibrationConfig
- ui/exercise/: ExerciseScreen, ExerciseViewModel, ReadyOverlay, BackgroundMusic
- ui/navigation/: WorkoutNavigation, WorkoutNavigationState
- MainActivity.kt

## 설계

### 구조
- 판정은 각자 폰에서 하고, 현재 총점·콤보·박자 번호만 덮어써서 주고받아. 영상과 관절 좌표는 보내지 마.
- 통신은 `MatchConnection` 인터페이스 뒤에 두고 `FakeMatchConnection`(AI 상대)과 `FirebaseMatchConnection`을 만들어. 화면, 점수 계산, 진행 규칙은 Firebase를 직접 참조하지 마.
- 대결 상태와 연결은 액티비티 범위 ViewModel(대결 ViewModel)이 가져. 운동 화면은 저장이 시작되면 사라지므로 거기에 두면 안 돼.
- 채보는 둘 다 `DEMO_CHART`. 대결에서는 `toleranceOffsetDeg`를 0으로 고정하고 `poseLatencyOffsetMs`는 그대로 써.

### 점수
- 순수 Kotlin 클래스로 만들어. `ExerciseState.lastResult`를 받고, 같은 `beatIndex`는 한 번만 세.
- `ExerciseState.combo`는 인식 실패를 성공으로 세므로 쓰지 마. 대결용 콤보를 따로 세.
- 상태는 화면이 아니라 ViewModel의 수집기 하나에서 받아. 마지막 상태에는 마지막 판정과 FINISHED가 함께 오니 `lastResult`를 먼저 반영하고 그다음 phase를 봐.
- `beatIndex`는 휴식을 포함해 매 박자 보내. 상대가 살아 있다는 신호로도 써.

### 시작
1. `ExerciseScreen`은 지금 카운트다운이 끝나면 `viewModel.start()`를 직접 불러. 여기에 `onReady` 콜백을 추가하고 기본 동작은 지금과 같게 둬.
2. 대결에서는 카운트다운이 끝나면 `ready=true`를 보내고 "상대를 기다리는 중"을 보여 줘. 회전해도 카운트다운을 다시 세지 않게 해.
3. 방장은 두 사람 모두 `ready`와 `connected`가 true일 때 `status=playing`을 써.
4. 방장은 그 쓰기의 성공 콜백 뒤에, 손님은 `playing`을 받은 뒤에 한 번만 시작해. Firebase는 서버 승인 전에 내 리스너를 먼저 부르므로 방장이 리스너만 보고 시작하면 안 돼. 시계 동기화는 하지 마.

### 끝내기
- 완주: 세션의 phase가 FINISHED일 때만 최종 `score`, `combo`, `beatIndex`, `finished=true`를 한 번에 써. 중도 종료도 같은 `finish()`를 타므로 phase로 구분해.
- 둘 다 `finished=true`면 먼저 본 쪽이 `status=finished`를 써. 이미 finished라서 거부되면 무시해.
- 먼저 끝난 사람은 "상대를 기다리는 중" 화면에서 기다려. 이때 앱을 닫아도 기권이 아니야.
- 기권(종료 버튼, 뒤로 가기): 확인창을 띄운 뒤 `leave()`를 불러. 재연결 리스너를 먼저 끄고, 내 `connected=false`와 `status=finished`를 한 번에 써.
- 끊김: 상대가 `finished=false`이고 상대의 `beatIndex`가 5초 동안 그대로이며 내 `.info/connected`가 true일 때만, 내 `finished=true`와 `status=finished`를 한 번에 써. 시작 직후는 `playing`을 본 때부터 세.
- 내가 끊긴 경우: 운동은 계속하고 "연결 확인 중"을 보여 줘. 내 쪽에서 상대를 기권 처리하지 마. 운동이 끝나고 10초 안에 다시 연결되지 않으면 "결과를 확인할 수 없음"으로 끝내.
- 백그라운드로 가면 `beatIndex` 전송을 멈춰. 5초 안에 돌아오면 다시 보내고, 넘으면 위의 끊김 규칙으로 기권이 돼. 화면 회전은 백그라운드로 보지 마.

### 승패 확정
`status=finished`가 서버에서 확인된 뒤의 데이터로만 정해. 내 쓰기가 진행 중이면 완료 콜백을 기다렸다가 봐. 두 폰이 같은 순수 함수를 써.
1. 둘 다 `finished=true`: 점수 비교, 같으면 무승부
2. 한 명만 `finished=true`: 그 사람 승리
3. 둘 다 `finished=false`: 한 명만 `connected=false`면 그 사람 패배, 아니면 경기 무효

### 방과 연결
- 방 리스너는 방 만들기나 입장이 성공한 뒤에 붙여. 없는 방인지, 방장이 `connected=true`인지는 입장 전에 확인해.
- 입장에 성공한 뒤 `.info/connected`가 true가 될 때마다 onDisconnect(`connected=false`)를 먼저 등록하고, 그다음 `connected=true`를 써. onDisconnect는 한 번 실행되면 사라져.
- 다시 연결됐을 때 입장용 쓰기를 반복하지 마. 거부돼.
- 대기 중 손님이 나가면 손님은 `connected=false`만 쓰고, 방장은 방을 지운 뒤 새 코드로 방을 다시 만들어.
- 대기 중 방장이 나가면 방을 지워. 손님은 방이 사라진 걸 보고 안내 뒤 홈으로 가.
- 재대결은 새 방으로 해.
- 앱이 강제 종료됐다가 복원되면 대결을 이어 하지 말고 홈으로 보내. 홈의 `activeWorkoutId` 자동 복귀는 혼자 운동용이니 대결에 쓰지 마.

### 기록과 결과 화면
- 운동 기록은 지금처럼 Room에 한 번만 저장해.
- 승패 화면은 저장 성공 여부와 상관없이 보여 줘. 저장에 실패하면 기존 "다시 저장"을 쓸 수 있게 해.
- "대결하기" 버튼도 "운동 시작"처럼 `saving`이나 `saveFailed`면 막아.

## Firebase 데이터
```
rooms/{6자리 숫자}
  hostUid, guestUid, createdAt
  status: waiting → playing → finished
  players/{uid}: ready, connected, finished (Boolean), score, combo, beatIndex (0 이상 숫자)
```

## 보안 규칙의 제약 (콘솔에 게시할 규칙 기준)
- 익명 로그인한 사용자만 방 코드로 읽을 수 있고, `rooms` 전체 목록은 읽을 수 없어.
- 방 전체를 setValue로 쓰면 거부돼. 방 만들기(`hostUid`, `status`, `createdAt`, 내 `players`)와 입장(`guestUid`, 내 `players`)은 updateChildren으로 여러 경로를 한 번에 써.
- 이미 있는 코드로 방을 만들면 거부돼. 새 코드로 몇 번만 다시 시도해.
- 입장은 `waiting`일 때만, `playing`은 손님이 있을 때 방장만, `finished`는 `playing`에서 두 참가자만 쓸 수 있어. 되돌릴 수 없어.
- `finished` 뒤에는 `players`를 쓸 수 없어.
- 자기 `players/{uid}`만 쓸 수 있고, 위에 없는 필드는 거부돼.
- 방 삭제는 방장이 `waiting`일 때만 할 수 있어.

## 단계

### 0. 빌드 확인
- `.\gradlew.bat testDebugUnitTest assembleDebug`를 실행해. 실패하면 원인과 해결 방법을 먼저 보고해.
- 통과하면 `feature/battle`을 만들어.

### 1. 점수와 진행 규칙 (Firebase 없이)
- 점수 계산, 승패 함수, 대결 진행 상태 기계, `MatchConnection` 인터페이스, `FakeMatchConnection`을 만들어.
- 시계는 기존 세션처럼 주입해서 JVM 테스트가 되게 해.
- 테스트: 콤보 5 경계, BAD와 인식 실패의 콤보 초기화, 중복 박자, 전부 PERFECT면 116점, 동점, 승패 확정 1~3번, 5초 끊김, 내가 끊겼을 때 상대를 기권 처리하지 않음, 먼저 끝낸 사람이 앱을 닫음.

### 2. 화면과 AI 대결
- 맨 먼저 디버그용 가짜 운동을 만들어. 에뮬레이터에는 사람이 안 잡혀 카운트다운이 멈추므로 `FakeExerciseSession`과 `DEMO_CHART`, `framingHint = OK`, 카메라 자리표시자를 쓰고 카메라 권한 검사를 건너뛰어. 디버그 빌드에서만 보이게 하고, `BuildConfig`가 필요하면 `buildConfig = true`를 추가해. 가짜끼리 항상 비기지 않게 등급 순서를 바꿀 수 있게 해.
- 홈의 "대결하기", 방 만들기·코드 입력·대기 화면, 운동 중 상대 점수와 콤보, 상대 기다리기, 승패 화면을 만들어.
- "AI 대결"이 인터넷 없이 처음부터 끝까지 되게 해. 이 버튼은 계속 남겨 둬.
- 화면 회전, 뒤로 가기, 종료 버튼, 저장 실패를 처리해.

### 3. Firebase 연결
- 시작하기 전에 새 보안 규칙 게시와 익명 로그인 사용 설정을 끝냈는지 나에게 물어봐.
- 익명 로그인, 방 만들기, 입장, 준비, 시작, 점수 전송, 완주, 기권을 구현해.
- 없는 방, 꽉 찬 방, 이미 시작한 방, 인터넷 끊김, 로그인 실패를 한국어로 안내해.
- 대결이 끝나거나 나가면 리스너를 모두 해제해.

### 4. 끊김 처리와 통합 테스트
- onDisconnect, 재연결, 백그라운드, 앱 강제 종료를 마무리해.
- 디버그 빌드의 승패 화면에 인식 실패 횟수를 보여 줘. 판정은 200ms 안의 프레임만 쓰므로 느린 폰은 대부분 실패할 수 있어.
- 폰과 에뮬레이터, 폰 2대로 확인할 테스트 순서를 체크리스트로 써 줘. 동시에 끝남, 한쪽 종료, 비행기 모드, 양쪽 끊김, 대기 중 나가기를 포함해.

## 단계가 끝날 때 보고
- 바꾼 파일과 이유
- 실행한 명령과 결과
- 내가 직접 확인할 방법
- 남은 문제

지금은 0단계만 해.
