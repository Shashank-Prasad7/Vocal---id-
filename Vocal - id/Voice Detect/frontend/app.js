const API_URL = 'http://localhost:8080/api/detect';

const startBtn = document.getElementById('startBtn');
const stopBtn  = document.getElementById('stopBtn');
const fileInput = document.getElementById('fileInput');
const dropArea = document.getElementById('dropArea');
const preview = document.getElementById('preview');
const statusEl = document.getElementById('status');
const logEl = document.getElementById('log');
const resultCard = document.getElementById('resultCard');
const languageEl = document.getElementById('language');
const confidenceEl = document.getElementById('confidence');
const confBar = document.getElementById('confBar');
const langEmoji = document.getElementById('langEmoji');
const resetBtn = document.getElementById('resetBtn');

let mediaRecorder = null;
let audioChunks = [];

function log(msg) {
  const t = new Date().toLocaleTimeString();
  logEl.textContent = `[${t}] ${msg}\n` + logEl.textContent;
}

const LANG_MAP = {
  en: { name: "English", flag: "gb" },
  de: { name: "German", flag: "de" },
  es: { name: "Spanish", flag: "es" },
  unknown: { name: "Unknown", flag: null }
};

startBtn.addEventListener('click', async () => {
  startBtn.disabled = true;
  stopBtn.disabled = false;
  statusEl.textContent = 'Requesting mic...';
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    mediaRecorder = new MediaRecorder(stream);
    audioChunks = [];

    mediaRecorder.ondataavailable = e => { if (e.data.size > 0) audioChunks.push(e.data); };
    mediaRecorder.onstart = () => { statusEl.textContent = 'Recording...'; log('Recording started'); };
    mediaRecorder.onstop = async () => {
      statusEl.textContent = 'Processing...'; log('Recording stopped');
      const blob = new Blob(audioChunks, { type: 'audio/wav' });
      preview.src = URL.createObjectURL(blob);
      preview.hidden = false;
      const file = new File([blob], 'recording.wav', { type: 'audio/wav' });
      await sendToServer(file);
    };
    mediaRecorder.start();
  } catch (err) {
    log('Mic error: ' + err.message);
    statusEl.textContent = 'Mic denied';
    startBtn.disabled = false;
    stopBtn.disabled = true;
  }
});

stopBtn.addEventListener('click', () => {
  if (mediaRecorder && mediaRecorder.state !== 'inactive') {
    mediaRecorder.stop();
    mediaRecorder.stream.getTracks().forEach(t => t.stop());
  }
  startBtn.disabled = false;
  stopBtn.disabled = true;
});

fileInput.addEventListener('change', async (e) => {
  const f = e.target.files[0];
  if (!f) return;
  preview.src = URL.createObjectURL(f);
  preview.hidden = false;
  statusEl.textContent = `File: ${f.name}`;
  log(`File selected: ${f.name}`);
  await sendToServer(f);
});

['dragenter', 'dragover'].forEach(ev => dropArea.addEventListener(ev, e => { e.preventDefault(); dropArea.classList.add('dragover'); }));
['dragleave', 'drop'].forEach(ev => dropArea.addEventListener(ev, e => { e.preventDefault(); dropArea.classList.remove('dragover'); }));
dropArea.addEventListener('drop', async (e) => {
  const f = e.dataTransfer.files?.[0];
  if (!f) return;
  preview.src = URL.createObjectURL(f);
  preview.hidden = false;
  statusEl.textContent = `Dropped: ${f.name}`;
  log(`Dropped: ${f.name}`);
  await sendToServer(f);
});

async function sendToServer(file) {
  try {
    statusEl.textContent = 'Uploading...';
    log(`Uploading ${file.name}`);
    const form = new FormData();
    form.append('audio', file);
    const resp = await fetch(API_URL, { method: 'POST', body: form });
    if (!resp.ok) throw new Error(`Server ${resp.status}`);
    const data = await resp.json();
    log('Success: ' + JSON.stringify(data));
    showResult(data);
    statusEl.textContent = 'Done!';
  } catch (err) {
    log('Error: ' + err.message);
    statusEl.textContent = 'Error: ' + err.message;
  }
}

function showResult(data) {
  resultCard.classList.remove('hidden');
  const langCode = (data.language || '').toLowerCase();
  const info = LANG_MAP[langCode] || { name: data.language_name || 'Unknown', flag: null };
  languageEl.textContent = info.name;
  
  // Display flag from local images folder
  if (info.flag) {
    langEmoji.innerHTML = `<img src="images/${info.flag}.png" alt="${info.name} flag">`;
  } else {
    langEmoji.innerHTML = `<img src="images/unknown.png" alt="Unknown">`;
  }

  const conf = data.confidence;
  if (typeof conf === 'number') {
    const percent = Math.round(conf * 100);
    confBar.style.width = percent + '%';
    confidenceEl.textContent = percent + '%';
  } else {
    confBar.style.width = '0%';
    confidenceEl.textContent = '—';
  }

  const existing = resultCard.querySelector('.transcribed-text');
  if (existing) existing.remove();

  const textEl = document.createElement('div');
  textEl.className = 'transcribed-text';
  textEl.textContent = data.transcribed_text ? `"${data.transcribed_text}"` : 'No speech';
  resultCard.appendChild(textEl);
}

resetBtn.addEventListener('click', () => {
  resultCard.classList.add('hidden');
  const textEl = resultCard.querySelector('.transcribed-text');
  if (textEl) textEl.remove();
  preview.hidden = true;
  preview.src = '';
  statusEl.textContent = 'Ready';
  log('UI reset');
});