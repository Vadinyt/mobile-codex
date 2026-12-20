/* Only labels captured from the packaged HTML and explicit t() calls are translated. */
(() => {
  'use strict';
  const catalog = window.MobileCodexEnglish || {};
  let native = {};
  try { native = JSON.parse(window.Native?.locale?.() || '{}'); } catch {}
  let choice = native.choice || localStorage.getItem('language') || 'system';
  const deviceLanguage = native.systemLanguage || navigator.language || 'en';
  const language = () => (choice === 'system' ? deviceLanguage : choice).toLowerCase().startsWith('ko') ? 'ko' : 'en';
  const t = (key, args = {}) => {
    const value = language() === 'ko' ? key : (catalog[key] ?? key);
    return value.replace(/\{([a-zA-Z]+)\}/g, (token, name) => Object.hasOwn(args, name) ? String(args[name]) : token);
  };
  const providerErrors = {
    '실행 중인 터미널 명령을 먼저 중지해 주세요.':'Stop the running terminal command first.',
    '초대한 에이전트의 작업을 중지한 뒤 파일이나 명령을 실행해 주세요.':'Stop the active agent work before changing files or running commands.',
    '이전 명령이 종료 중입니다. 잠시 후 다시 보내 주세요.':'The previous command is terminating. Try again shortly.',
    '작업 폴더가 없는 대화입니다. 참가자 설정에서 권한을 \'대화만\'으로 바꿔 주세요.':'This chat has no project folder. Change participant permissions to Chat only.',
    '이 에이전트에게 허용되지 않은 도구입니다.':'This tool is not permitted for this agent.',
    '앱의 파일 권한이 읽기 전용입니다.':'The app file permission is read-only.',
    '승인한 명령이 실행 중입니다. 명령이 끝난 뒤 다음 작업을 요청해 주세요.':'An approved command is running. Wait until it has ended.',
    '이 작업에 대한 승인이 없거나 작업 차례가 바뀌었습니다.':'Approval is missing or the write slot has changed.',
    '에이전트 연결이 종료되었습니다.':'The agent connection closed.',
    '발언이 종료되었습니다.':'The agent turn has ended.',
    'Android 연결 응답 시간이 초과됐습니다.':'Android connection timed out.',
    'Android 연결이 종료되었습니다.':'Android connection closed.',
    'Antigravity 응답 오류':'Antigravity response error.',
    'CLI 구조화 응답을 읽지 못했습니다.':'Could not read the CLI response.',
    'CLI 출력 제한을 초과했습니다.':'CLI output exceeded the limit.',
    'CLI 출력을 읽지 못했습니다.':'Could not read CLI output.',
    'CLI 로그인을 시작합니다.\n':'Starting CLI sign-in.\n',
    'Linux 도구 갱신과 CLI 설치를 시작합니다.\n':'Starting Linux tools and CLI installation.\n',
    'CLI 설치를 눌러 앱 내부 Linux에 설치해 주세요.':'Install the CLI in the in-app Linux environment.',
    'CLI 실행 실패. Linux 라이브러리와 설치 상태를 확인해 주세요.':'CLI execution failed. Check the Linux installation and libraries.',
    '세션 스트리밍을 지원하는 CLI로 업데이트해 주세요.':'Update the CLI to support session streaming.',
    '로그인을 눌러 CLI 계정 연결을 완료해 주세요.':'Sign in to connect your CLI account.',
    '계정 상태를 확인하지 못했습니다. 로그인이 끊긴 것은 아닐 수 있으니 잠시 뒤 상태 확인을 다시 눌러 주세요.':'Could not verify account status. Check again shortly.',
    '공급자 목록에 없는 모델입니다. 준비 상태를 새로 확인해 주세요.':'The model is not in the provider catalog. Refresh its status.',
    '공급자 설치와 로그인을 확인해 주세요.':'Check provider installation and sign-in.',
    '공급자 연결이 종료되었습니다.':'Provider connection closed.',
    '공급자가 세션 ID를 반환하지 않았습니다.':'The provider did not return a session ID.',
    '공급자의 발언을 먼저 중지해 주세요.':'Stop the provider turn first.',
    '공급자의 설치·로그인 또는 종료를 먼저 마쳐 주세요.':'Finish provider installation, sign-in or shutdown first.',
    '공급자의 자동 검토가 활성화되지 않았습니다.':'Provider automatic review is not enabled.',
    'Claude가 자동 검토 모드를 활성화하지 못했습니다. CLI·모델·계정 설정을 확인하거나 승인 방식을 다시 선택해 주세요.':'Claude could not activate automatic review. Check its CLI, model, and account, or select a different approval policy.',
    '이 CLI 또는 모델에서 자동 검토를 사용할 수 없습니다. 참가자 승인 방식을 다시 선택해 주세요.':'Automatic review is unavailable for this CLI or model. Select another participant approval policy.',
    '대화 ID가 올바르지 않습니다.':'Invalid conversation ID.',
    '모델 목록을 불러오지 못했습니다. 계정에서 다시 조회해 주세요.':'Could not load models. Refresh the account catalog.',
    '참가자 설정에서 사용할 모델을 선택해 주세요.':'Select a model in participant settings.',
    '참가자 설정에서 추론 강도를 선택해 주세요.':'Choose reasoning effort in participant settings.',
    '이 모델이 제공하지 않는 추론 설정입니다.':'This model does not support the requested reasoning effort.',
    '발언이 중지되었습니다.':'Agent turn stopped.',
    '사용자가 작업을 거절했습니다.':'The user declined the operation.',
    '설치 또는 로그인으로 확인을 중단했습니다.':'Status check interrupted by installation or sign-in.',
    '설치 파일 내용 또는 크기가 올바르지 않습니다.':'Invalid installer content or size.',
    '에이전트 실행 ID가 올바르지 않습니다.':'Invalid agent run ID.',
    '에이전트 연결을 종료하고 있습니다.':'Closing the agent connection.',
    '에이전트에게 보낼 문맥이 비어 있거나 너무 깁니다.':'The agent context is empty or too long.',
    '응답 시간이 10분을 초과했습니다.':'The response exceeded the ten-minute timeout.',
    '응답이 1,000,000자 제한을 초과했습니다.':'The response exceeded the one-million-character limit.',
    '이 참가자가 이미 답하고 있습니다. 먼저 중지해 주세요.':'This participant is already responding. Stop it first.',
    '이미지 첨부 데이터가 올바르지 않습니다.':'Invalid image attachment data.',
    '이미지 첨부 용량이 너무 큽니다.':'Image attachments are too large.',
    '이미지 첨부 형식이 올바르지 않습니다.':'Invalid image attachment format.',
    '읽기 전용 방에서는 수정·실행할 수 없습니다.':'File changes and execution are unavailable in read-only rooms.',
    '입력을 전달하지 못했습니다. 설치 또는 로그인 상태를 확인해 주세요.':'Could not send input. Check installation or sign-in.',
    '입력이 너무 깁니다.':'Input is too long.',
    '작업이 중지되었습니다.':'The operation was stopped.',
    '준비 상태 확인 시간이 초과됐습니다.':'CLI status check timed out.',
    '지원하지 않는 승인 방식입니다.':'Unsupported approval policy.',
    '이 공급자가 지원하지 않는 승인 방식입니다.':'This provider does not support the approval policy.',
    '진행 중인 설치 또는 로그인이 없습니다.':'No installation or sign-in is running.',
    '진행 중인 설치 또는 로그인을 먼저 마쳐 주세요.':'Finish the ongoing installation or sign-in first.'
  };
  function providerError(value) {
    if(typeof value!=='string'||language()==='ko')return value;
    if(Object.hasOwn(providerErrors,value))return providerErrors[value];
    let match=/^CLI가 종료되었습니다 \(([-\d]+|null)\)\. 준비 상태를 확인해 주세요\.$/.exec(value);
    if(match)return 'CLI exited ('+match[1]+'). Check provider status.';
    match=/^CLI 확인에 실패했습니다 \(([-\d]+|null)\)\. Linux 도구를 설치·활성화해 주세요\.$/.exec(value);
    if(match)return 'CLI status check failed ('+match[1]+'). Check the in-app Linux tools.';
    const prefixes={'CLI를 실행하지 못했습니다: ':'Could not start CLI: ','공식 CLI 설치 파일 다운로드 실패: ':'CLI installer download failed: ','잘못된 CLI 옵션입니다: ':'Invalid CLI option: '};
    for(const [key,translated] of Object.entries(prefixes))if(value.startsWith(key))return translated+value.slice(key.length);
    return t(value);
  }
  const bindings = [];
  const walk = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  while (walk.nextNode()) {
    const node = walk.currentNode, raw = node.textContent, key = raw.trim();
    if (!catalog[key]) continue;
    bindings.push({node, key, raw, last:raw});
  }
  for (const node of document.querySelectorAll('*')) {
    for (const attribute of ['aria-label', 'title', 'placeholder', 'data-prompt']) {
      const key = node.getAttribute(attribute);
      if (catalog[key]) bindings.push({node, key, attribute, last:key});
    }
  }
  function apply() {
    document.documentElement.lang = language();
    for (const b of bindings) {
      if (!b.node.isConnected) continue;
      const current = b.attribute ? b.node.getAttribute(b.attribute) : b.node.textContent;
      // A dynamic label has taken ownership. Never overwrite its data with static text.
      if (current !== b.last) continue;
      const value = b.attribute ? t(b.key) : b.raw.replace(b.key, t(b.key));
      if (b.attribute) b.node.setAttribute(b.attribute, value); else b.node.textContent = value;
      b.last = value;
    }
  }
  window.MobileCodexLocale = {t, providerError, language, choice:() => choice, apply,
    set(value) { choice = ['system','en','ko'].includes(value) ? value : 'system'; localStorage.setItem('language', choice); apply(); }};
  apply();
})();
