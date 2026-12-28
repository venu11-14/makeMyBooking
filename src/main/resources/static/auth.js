const signIn = document.getElementById('sign-in');
const signUp = document.getElementById('sign-up');
const reset = document.getElementById('password-reset');
const form = signIn || signUp || reset;
const verificationUrl = '/api/email-verification/' + (reset ? 'reset/' : '');
const submit = form.querySelector('button[type="submit"]');
const status = document.getElementById('auth-status');
const background = document.querySelector('.auth-slides');
const backgroundToggle = document.querySelector('.background-toggle');
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');

function updateBackgroundMotion() {
  background.classList.toggle('is-animated', !reducedMotion.matches);
  if (backgroundToggle) backgroundToggle.hidden = reducedMotion.matches;
}

backgroundToggle?.addEventListener('click', () => {
  const paused = background.classList.toggle('is-paused');
  backgroundToggle.textContent = paused ? 'Resume background' : 'Pause background';
});
reducedMotion.addEventListener('change', updateBackgroundMotion);
updateBackgroundMotion();

function setupEmailVerification(csrf) {
  const email = form.elements.email;
  const send = document.getElementById('send-code');
  const verify = document.getElementById('verify-code');
  const code = document.getElementById('email-code');
  const feedback = document.getElementById('email-verification-status');
  const createHint = document.getElementById('create-account-hint');
  const emailNext = document.getElementById('email-next');
  const passwordFields = document.getElementById('reset-password-fields');
  let verifiedEmail = '';
  let codeSent = false;
  let resendAt = 0;
  let countdown;
  let actionInProgress = '';

  function updateResendButton() {
    if (verifiedEmail && verifiedEmail === email.value) {
      send.disabled = true;
      send.textContent = 'OTP verified';
      return;
    }
    const busy = actionInProgress !== '';
    const wait = Math.max(0, Math.ceil((resendAt - Date.now()) / 1000));
    send.disabled = busy || wait > 0;
    const resendLabel = 'Resend in ' + Math.floor(wait / 60) + ':' + String(wait % 60).padStart(2, '0');
    send.textContent = actionInProgress === 'send' ? 'Sending code…' :
      wait > 0 ? resendLabel : codeSent ? 'Resend OTP' : 'Send OTP';
  }

  function showFeedback(message, result = '') {
    feedback.textContent = message;
    feedback.dataset.result = result;
  }

  function updateControls() {
    updateResendButton();
    const busy = actionInProgress !== '';
    const verified = verifiedEmail !== '' && verifiedEmail === email.value;
    submit.disabled = busy || !verified;
    if (emailNext) emailNext.disabled = busy || !verified;
    if (passwordFields) passwordFields.hidden = !verified;
    submit.textContent = actionInProgress === 'save'
      ? (reset ? 'Updating password…' : 'Creating account…')
      : (reset ? 'Update password' : 'Create account');
    if (createHint) createHint.textContent = verified
      ? 'Email verified. Complete the form to create your account.'
      : 'Verify your email to enable account creation.';
    verify.disabled = busy || !codeSent || verified;
    verify.textContent = actionInProgress === 'verify' ? 'Verifying…' : 'Verify OTP';
    code.disabled = busy || !codeSent || verified;
    email.readOnly = busy;
  }

  function startCountdown(seconds) {
    clearInterval(countdown);
    resendAt = Date.now() + seconds * 1000;
    countdown = setInterval(() => {
      updateResendButton();
      if (Date.now() >= resendAt) clearInterval(countdown);
    }, 1000);
    updateControls();
  }

  async function request(action, data) {
    const response = await fetch(verificationUrl + action, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': csrf },
      body: JSON.stringify({ email: email.value, ...data })
    });
    const result = await response.json().catch(() => ({}));
    if (!response.ok) {
      if (result.retryAfterSeconds) startCountdown(result.retryAfterSeconds);
      throw new Error(result.detail || 'Email verification failed. Try again.');
    }
    return result;
  }

  function requireVerification() {
    verifiedEmail = '';
    codeSent = false;
    code.value = '';
    showFeedback('Enter your email and click Send OTP.');
    clearInterval(countdown);
    resendAt = 0;
    updateControls();
  }
  email.addEventListener('input', requireVerification);

  send.addEventListener('click', async () => {
    if (!email.reportValidity()) {
      showFeedback('Enter a valid email address first.', 'error');
      return;
    }
    actionInProgress = 'send';
    showFeedback('Sending a verification code to ' + email.value + '…');
    updateControls();
    try {
      const result = await request('send');
      verifiedEmail = '';
      codeSent = true;
      code.value = '';
      showFeedback(reset
        ? 'If this email is registered, a code will arrive shortly. It expires in 2 minutes.'
        : 'Code sent. Check your inbox or spam folder. The code expires in 2 minutes.');
      startCountdown(result.resendSeconds);
    } catch (error) {
      showFeedback(error.message, 'error');
    } finally {
      actionInProgress = '';
      updateControls();
    }
  });

  verify.addEventListener('click', async () => {
    if (!/^[0-9]{6}$/.test(code.value)) {
      showFeedback('Enter the 6-digit code from your email.', 'error');
      return;
    }
    actionInProgress = 'verify';
    showFeedback('Checking your verification code…');
    updateControls();
    try {
      await request('verify', { code: code.value });
      verifiedEmail = email.value;
      clearInterval(countdown);
      resendAt = 0;
      showFeedback('Email verified.', 'success');
    } catch (error) {
      showFeedback(error.message, 'error');
    } finally {
      actionInProgress = '';
      updateControls();
    }
  });
  code.addEventListener('input', () => {
    if (feedback.dataset.result === 'error') showFeedback('Click Verify OTP to check the code.');
  });
  code.addEventListener('keydown', event => {
    if (event.key === 'Enter') {
      event.preventDefault();
      if (!verify.disabled) verify.click();
    }
  });
  showFeedback('Enter your email and click Send OTP.');
  updateControls();
  return {
    isVerified: () => !actionInProgress && verifiedEmail !== '' && verifiedEmail === email.value,
    requireVerification,
    setBusy: value => {
      actionInProgress = value ? 'save' : '';
      updateControls();
    }
  };
}

async function initializeAuth() {
  const response = await fetch('/api/session');
  if (!response.ok) throw new Error('Could not start your session. Refresh the page and try again.');
  const account = await response.json();
  if (account.email) {
    location.replace('/');
    return;
  }

  if (signIn) {
    form.elements._csrf.value = account.csrf;
    const query = new URLSearchParams(location.search);
    if (query.get('role') === 'BUSINESS') form.elements.role.value = 'BUSINESS';
    if (query.has('created')) status.textContent = 'Account created. Sign in to continue.';
    if (query.has('passwordUpdated')) status.textContent = 'Password updated. Sign in with your new password.';
    if (query.has('loginError')) status.textContent = 'Sign-in failed. Check your email and password.';
    if (query.has('accountTypeError')) status.textContent = 'Choose the account type you registered with.';
    submit.disabled = false;
  } else {
    const emailVerification = setupEmailVerification(account.csrf);
    const steps = [...form.querySelectorAll('[data-registration-step]')];
    const progress = [...document.querySelectorAll('.registration-steps li')];
    let currentStep = reset ? 3 : 1;

    function showStep(step, focus = true) {
      currentStep = step;
      steps.forEach((section, index) => { section.hidden = index + 1 !== step; });
      progress.forEach((item, index) => {
        if (index + 1 === step) item.setAttribute('aria-current', 'step');
        else item.removeAttribute('aria-current');
      });
      if (focus) steps[step - 1].querySelector('h2').focus({ preventScroll: true });
    }

    const { firstName, lastName, password, confirmPassword } = form.elements;
    const fullName = document.getElementById('full-name');
    const updateFullName = () => {
      fullName.value = [firstName.value.trim(), lastName.value.trim()].filter(Boolean).join(' ');
    };
    const checkPasswords = () => {
      const value = password.value;
      const rules = [
        ['length', value.length >= 8 && value.length <= 20],
        ['letter', /[A-Za-z]/.test(value)],
        ['digit', /[0-9]/.test(value)],
        ['special', /[\x21-\x2F\x3A-\x40\x5B-\x60\x7B-\x7E]/.test(value)],
        ['match', value !== '' && value === confirmPassword.value]
      ];
      for (const [name, met] of rules) {
        document.getElementById('rule-' + name).classList.toggle('is-met', met);
      }
      const summary = document.getElementById('password-rules-summary');
      const remaining = rules.filter(([, met]) => !met).map(([name]) =>
        document.getElementById('rule-' + name).textContent.trim());
      const message = remaining.length ? 'Still needed: ' + remaining.join('; ') : 'All password requirements met.';
      if (summary.textContent !== message) summary.textContent = message;
      password.setCustomValidity(value && rules.slice(0, 4).some(([, met]) => !met)
        ? 'Complete all password requirements.' : '');
      confirmPassword.setCustomValidity(
        confirmPassword.value && confirmPassword.value !== password.value ? 'The passwords do not match.' : ''
      );
    };
    password.addEventListener('input', checkPasswords);
    confirmPassword.addEventListener('input', checkPasswords);
    checkPasswords();
    if (signUp) {
      firstName.addEventListener('input', updateFullName);
      lastName.addEventListener('input', updateFullName);
      updateFullName();
      document.getElementById('details-next').addEventListener('click', () => {
        const fields = steps[0].querySelectorAll('input, select');
        if ([...fields].every(field => field.reportValidity())) showStep(2);
      });
      document.getElementById('email-next').addEventListener('click', () => {
        if (emailVerification.isVerified()) showStep(3);
      });
      for (const button of form.querySelectorAll('[data-back-to]')) {
        button.addEventListener('click', () => showStep(Number(button.dataset.backTo)));
      }
      showStep(1, false);
    }
    form.addEventListener('submit', async event => {
      event.preventDefault();
      if (currentStep !== 3 || !emailVerification.isVerified()) return;
      checkPasswords();
      const invalidStep = steps.findIndex(step => step.querySelector(':invalid'));
      if (invalidStep !== -1 && invalidStep + 1 !== currentStep) showStep(invalidStep + 1);
      if (!form.reportValidity()) return;
      emailVerification.setBusy(true);
      status.textContent = '';
      const values = Object.fromEntries(new FormData(form));
      try {
        const response = await fetch(reset ? verificationUrl + 'password' : '/api/accounts', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json', 'X-CSRF-TOKEN': account.csrf },
          body: JSON.stringify(values)
        });
        if (!response.ok) {
          const error = await response.json().catch(() => ({}));
          if (error.verificationRequired) {
            emailVerification.requireVerification();
            if (signUp) showStep(2);
          }
          throw new Error(error.detail || 'Could not save your changes. Check your details and try again.');
        }
        const query = reset ? '?passwordUpdated' :
          '?' + new URLSearchParams({ created: '1', role: values.role });
        location.replace('/sign-in.html' + query);
      } catch (error) {
        status.textContent = error.message;
        emailVerification.setBusy(false);
      }
    });
  }
}

initializeAuth().catch(() => {
  const message = 'Could not connect to the app. Check that Spring Boot is running, then reload this page.';
  status.textContent = message;
  const feedback = document.getElementById('email-verification-status');
  if (feedback) feedback.textContent = '';
});
