import React, { useState, useEffect } from 'react';
import { 
  Activity, Map as MapIcon, Wifi, Navigation, Play, Database, 
  Radio, Grid, Sun, Thermometer, Compass, MessageSquare, 
  AudioLines, ScanText, Magnet, Mountain, ArrowUpRight,
  Settings, ChevronDown, Check
} from 'lucide-react';

// Utilizing standard Android spring physics cubic-beziers for the bouncy feel
const spring = "transition-all duration-500 ease-[cubic-bezier(0.2,1.15,0.4,1)]";
const squish = `active:scale-[0.92] ${spring} cursor-pointer select-none`;
const morphFAB = `active:scale-[0.85] active:rounded-[36px] ${spring}`;

export default function App() {
  const [activeTab, setActiveTab] = useState('sensors');
  const [isSheetOpen, setSheetOpen] = useState(false);

  // Material 3 / 4 Expressive Dark Theme Tokens
  const theme = {
    surface: 'bg-[#141218]',
    onSurface: 'text-[#E6E0E9]',
    onSurfaceVariant: 'text-[#CAC4D0]',
    surfaceContainerLow: 'bg-[#1D1B20]',
    surfaceContainer: 'bg-[#211F26]',
    surfaceContainerHigh: 'bg-[#2B2930]',
    surfaceContainerHighest: 'bg-[#36343B]',
    primary: 'text-[#D0BCFF]',
    primaryContainer: 'bg-[#4F378B]',
    onPrimaryContainer: 'text-[#EADDFF]',
    secondaryContainer: 'bg-[#4A4458]',
    onSecondaryContainer: 'text-[#E8DEF8]',
    outlineVariant: 'border-[#49454F]',
    errorContainer: 'bg-[#8C1D18]',
    onErrorContainer: 'text-[#F9DEDC]',
  };

  return (
    <div className="flex justify-center items-center min-h-screen bg-black p-4 font-sans selection:bg-[#4F378B]">
      {/* Inject custom styles for overscroll bounce simulation */}
      <style>{`
        .overscroll-bounce { overscroll-behavior-y: contain; }
        .stagger-in { animation: slideUpFade 0.6s cubic-bezier(0.2,1.15,0.4,1) forwards; opacity: 0; transform: translateY(20px); }
        @keyframes slideUpFade { to { opacity: 1; transform: translateY(0); } }
        /* Hide scrollbar for cleaner UI */
        .no-scrollbar::-webkit-scrollbar { display: none; }
        .no-scrollbar { -ms-overflow-style: none; scrollbar-width: none; }
      `}</style>

      {/* Mobile Device Container */}
      <div className={`w-full max-w-md h-[850px] ${theme.surface} ${theme.onSurface} rounded-[40px] overflow-hidden shadow-2xl relative flex flex-col font-['Roboto',sans-serif]`}>
        
        {/* Status Bar */}
        <div className="flex justify-between items-center px-6 py-4 text-sm font-medium z-10">
          <span>18:41</span>
          <div className="flex space-x-3 items-center">
            <span className={`text-[11px] font-bold ${theme.primary} px-3 py-1 rounded-full ${theme.primaryContainer} ${squish}`}>
              Zero Network
            </span>
            <Wifi size={16} />
            <div className="flex gap-[2px]">
              <div className={`w-1 h-3 rounded-full ${theme.onSurface}`}></div>
              <div className={`w-1 h-3 rounded-full ${theme.onSurface}`}></div>
              <div className={`w-1 h-3 rounded-full ${theme.onSurface}`}></div>
              <div className={`w-1 h-3 rounded-full ${theme.onSurface}`}></div>
            </div>
          </div>
        </div>

        {/* Medium Top App Bar */}
        <header className="px-5 pb-2 pt-2 z-10 flex justify-between items-end h-16">
          <h1 className="text-3xl font-normal tracking-tight">Field Tools</h1>
          <button 
            onClick={() => setSheetOpen(true)}
            className={`p-2 rounded-full bg-transparent hover:${theme.surfaceContainerHigh} ${squish}`}
          >
            <Settings size={24} />
          </button>
        </header>

        {/* Main Content Area (With Simulated Overscroll) */}
        <main className="flex-1 overflow-y-auto pb-28 overscroll-bounce px-2 no-scrollbar">
          {activeTab === 'sensors' && <AnimatedSensorsScreen theme={theme} />}
          {activeTab === 'comms' && <CommsScreen theme={theme} />}
          {activeTab === 'map' && <MapScreen theme={theme} />}
          {activeTab === 'audio' && <AudioScreen theme={theme} />}
          {activeTab === 'tools' && <ToolsScreen theme={theme} />}
        </main>

        {/* Material Expressive Bottom Navigation */}
        <nav className={`absolute bottom-0 w-full ${theme.surfaceContainer} flex justify-around pb-8 pt-4 px-2 z-40 rounded-t-[32px]`}>
          <NavItem icon={<Activity size={24} strokeWidth={2.5} />} label="Sensors" isActive={activeTab === 'sensors'} onClick={() => setActiveTab('sensors')} theme={theme} />
          <NavItem icon={<Radio size={24} strokeWidth={2.5} />} label="Comms" isActive={activeTab === 'comms'} onClick={() => setActiveTab('comms')} theme={theme} />
          <NavItem icon={<MapIcon size={24} strokeWidth={2.5} />} label="Map" isActive={activeTab === 'map'} onClick={() => setActiveTab('map')} theme={theme} />
          <NavItem icon={<AudioLines size={24} strokeWidth={2.5} />} label="Audio" isActive={activeTab === 'audio'} onClick={() => setActiveTab('audio')} theme={theme} />
          <NavItem icon={<Grid size={24} strokeWidth={2.5} />} label="Tools" isActive={activeTab === 'tools'} onClick={() => setActiveTab('tools')} theme={theme} />
        </nav>

        {/* Dynamic Bottom Sheet (Android 15+ Style) */}
        <BottomSheet isOpen={isSheetOpen} onClose={() => setSheetOpen(false)} theme={theme} />
      </div>
    </div>
  );
}

function AnimatedSensorsScreen({ theme }) {
  const [data, setData] = useState({
    height: 142.5, temp: 34.2, magnetic: 48.5, light: 5240, pitch: 12.0, roll: -3.0
  });

  useEffect(() => {
    const interval = setInterval(() => {
      setData(prev => ({
        height: prev.height + (Math.random() * 0.4 - 0.2),
        temp: prev.temp + (Math.random() * 0.2 - 0.1),
        magnetic: prev.magnetic + (Math.random() * 2 - 1),
        light: Math.max(100, prev.light + (Math.random() * 200 - 100)),
        pitch: prev.pitch + (Math.random() * 0.6 - 0.3),
        roll: prev.roll + (Math.random() * 0.4 - 0.2)
      }));
    }, 1000);
    return () => clearInterval(interval);
  }, []);

  return (
    <div className="p-2 space-y-3 stagger-in">
      
      <div className="grid grid-cols-2 gap-3">
        {/* Height / Altimeter */}
        <SensorPanel title="Elevation" theme={theme}>
          <div className="flex justify-between items-start mb-4">
            <div>
              <div className="text-[36px] font-normal leading-none tracking-tighter">{data.height.toFixed(1)}</div>
              <div className={`text-sm mt-1 ${theme.onSurfaceVariant}`}>Meters</div>
            </div>
            <div className={`p-3 rounded-[16px] ${theme.surfaceContainerHighest}`}>
              <Mountain size={22} className="text-[#A8C7FA]" />
            </div>
          </div>
          <div className="w-full h-3 bg-[#0F0D13] rounded-full overflow-hidden">
            <div className="h-full bg-[#A8C7FA] transition-all duration-1000 rounded-full" style={{ width: '45%' }}></div>
          </div>
        </SensorPanel>

        {/* Temperature */}
        <SensorPanel title="Surface Temp" theme={theme}>
          <div className="flex justify-between items-start mb-4">
            <div>
              <div className="text-[36px] font-normal leading-none tracking-tighter">{data.temp.toFixed(1)}°</div>
              <div className={`text-sm mt-1 ${theme.onSurfaceVariant}`}>Celsius</div>
            </div>
            <div className={`p-3 rounded-[16px] ${theme.surfaceContainerHighest}`}>
              <Thermometer size={22} className="text-[#FFB4AB]" />
            </div>
          </div>
          <div className="relative w-full h-3 bg-[#0F0D13] rounded-full">
            <div className="absolute inset-0 rounded-full bg-gradient-to-r from-[#A8C7FA] via-[#FFD073] to-[#FFB4AB] opacity-90"></div>
            <div 
              className="absolute top-1/2 -translate-y-1/2 w-4 h-5 bg-white rounded-full shadow-lg transition-all duration-1000"
              style={{ left: `${Math.min(90, Math.max(0, (data.temp / 50) * 100))}%` }}
            ></div>
          </div>
        </SensorPanel>

        {/* Metal / EMF Detector */}
        <SensorPanel title="EMF Field" theme={theme}>
          <div className="flex justify-between items-start mb-4">
            <div>
              <div className="text-[36px] font-normal leading-none tracking-tighter">{Math.abs(data.magnetic).toFixed(0)}</div>
              <div className={`text-sm mt-1 ${theme.onSurfaceVariant}`}>Microteslas</div>
            </div>
            <div className={`p-3 rounded-[16px] ${theme.surfaceContainerHighest}`}>
              <Magnet size={22} className="text-[#81C995]" />
            </div>
          </div>
          <div className="w-full flex justify-start items-center gap-1.5 h-3">
            {[1, 2, 3, 4, 5].map(i => (
              <div key={i} className={`h-full rounded-full transition-colors duration-500 ${i * 20 <= data.magnetic ? 'bg-[#81C995] w-8' : 'bg-[#0F0D13] w-3'}`}></div>
            ))}
          </div>
        </SensorPanel>

        {/* Light Meter */}
        <SensorPanel title="Illuminance" theme={theme}>
          <div className="flex justify-between items-start mb-4">
            <div>
              <div className="text-[36px] font-normal leading-none tracking-tighter">{(data.light / 1000).toFixed(1)}k</div>
              <div className={`text-sm mt-1 ${theme.onSurfaceVariant}`}>Lux</div>
            </div>
            <div className={`p-3 rounded-[16px] ${theme.surfaceContainerHighest}`}>
              <Sun size={22} className="text-[#FFD073]" />
            </div>
          </div>
          <div className="w-full flex justify-center items-center h-3">
             <div className="relative flex items-center justify-center">
                <div className="absolute w-12 h-12 bg-[#FFD073]/20 rounded-full animate-ping"></div>
                <div className="absolute w-4 h-4 bg-[#FFD073] rounded-full"></div>
             </div>
          </div>
        </SensorPanel>
      </div>

      {/* Vehicle Tilt & Level */}
      <div className={`${theme.surfaceContainerHigh} rounded-[32px] p-6 relative overflow-hidden mt-3 ${squish}`}>
        <div className="relative z-10">
          <div className="flex justify-between items-center mb-6">
            <div className="flex items-center gap-3">
              <div className={`p-3 rounded-[16px] ${theme.surfaceContainerHighest}`}>
                <Compass size={22} className={theme.primary} />
              </div>
              <h2 className="text-xl font-medium">Vehicle Level</h2>
            </div>
          </div>

          <div className="flex justify-between items-center">
            <div className="space-y-6">
              <div>
                <div className={`text-sm font-medium ${theme.onSurfaceVariant} mb-1`}>Pitch</div>
                <div className="text-3xl font-normal flex items-center gap-2">
                  {Math.abs(data.pitch).toFixed(1)}° 
                </div>
              </div>
              <div>
                <div className={`text-sm font-medium ${theme.onSurfaceVariant} mb-1`}>Roll</div>
                <div className="text-3xl font-normal flex items-center gap-2">
                  {Math.abs(data.roll).toFixed(1)}°
                </div>
              </div>
            </div>

            <div className={`w-36 h-36 rounded-full ${theme.surfaceContainerHighest} relative overflow-hidden flex items-center justify-center shadow-inner`}>
              <div 
                className="absolute inset-[-50%] transition-transform duration-300 ease-linear"
                style={{ transform: `rotate(${data.roll}deg) translateY(${data.pitch * 1.5}px)` }}
              >
                <div className="w-full h-1/2 bg-[#A8C7FA]/30"></div>
                <div className="w-full h-1/2 bg-[#81C995]/30 border-t-[3px] border-[#81C995]"></div>
              </div>
              <div className={`w-20 h-1 ${theme.onSurface} absolute z-10 rounded-full`}></div>
              <div className={`w-1 h-5 ${theme.onSurface} absolute z-10 rounded-full`}></div>
              <div className={`w-4 h-4 rounded-full border-[3px] border-[#141218] ${theme.onSurface} absolute z-10`}></div>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}

function SensorPanel({ title, children, theme }) {
  return (
    <div className={`${theme.surfaceContainerHigh} rounded-[32px] p-5 flex flex-col justify-between ${squish}`}>
      <div className={`text-sm font-medium ${theme.onSurfaceVariant} mb-4`}>{title}</div>
      <div>{children}</div>
    </div>
  );
}

// --- Comms Screen ---

function CommsScreen({ theme }) {
  const [commsTab, setCommsTab] = useState('mesh');
  
  return (
    <div className="p-2 h-full flex flex-col stagger-in">
      {/* Expressive Filter Chips */}
      <div className="flex gap-2 mb-4 overflow-x-auto no-scrollbar py-1">
        <FilterChip label="P2P Mesh" active={commsTab === 'mesh'} onClick={() => setCommsTab('mesh')} theme={theme} icon={<MessageSquare size={16}/>} />
        <FilterChip label="RF Scanner" active={commsTab === 'rf'} onClick={() => setCommsTab('rf')} theme={theme} icon={<Wifi size={16}/>} />
      </div>

      {commsTab === 'mesh' ? (
        <div className={`flex-1 ${theme.surfaceContainerHigh} rounded-[32px] flex flex-col overflow-hidden ${spring}`}>
          <div className={`${theme.surfaceContainerHighest} p-5 flex justify-between items-center`}>
            <span className="text-sm font-bold flex items-center gap-3">
              <div className="w-2.5 h-2.5 rounded-full bg-[#81C995] animate-pulse"></div>
              Taguig_Team_Net
            </span>
            <span className={`text-xs font-medium ${theme.onSurfaceVariant}`}>2 Peers</span>
          </div>
          <div className="flex-1 p-5 space-y-6 overflow-y-auto">
            <ChatMessage sender="OnePlus 8 Pro" text="Found the structural damage. Logging coordinates." time="18:32" isSelf={false} theme={theme} />
            <ChatMessage sender="You (Pixel 9 Pro)" text="Copy that. I'm taking IR temperature readings now." time="18:35" isSelf={true} theme={theme} />
          </div>
          <div className={`p-4 bg-[#141218] m-2 rounded-[28px] flex gap-3 items-center`}>
            <input type="text" placeholder="Message via Wi-Fi Direct" className={`flex-1 bg-transparent px-3 py-2 text-[15px] focus:outline-none transition-colors`} />
            <button className={`p-3 rounded-full ${theme.primaryContainer} ${theme.onPrimaryContainer} ${squish}`}>
              <Navigation size={22} className="rotate-90" />
            </button>
          </div>
        </div>
      ) : (
        <div className="space-y-3">
          <RfItem ssid="hidden_network" type="Wi-Fi" channel="11" signal="-45 dBm" str={90} theme={theme} />
          <RfItem ssid="UAV_Drone_Link" type="Wi-Fi" channel="149" signal="-62 dBm" str={65} theme={theme} />
          <RfItem ssid="Survey_Equip_BLE" type="Bluetooth" channel="BLE" signal="-80 dBm" str={30} theme={theme} />
        </div>
      )}
    </div>
  );
}

function FilterChip({ label, active, onClick, theme, icon }) {
  return (
    <button 
      onClick={onClick}
      className={`flex items-center gap-2 px-5 py-2.5 rounded-full text-sm font-medium border ${squish} ${
        active ? `${theme.secondaryContainer} ${theme.onSecondaryContainer} border-transparent` 
               : `${theme.surfaceContainerHigh} ${theme.onSurfaceVariant} ${theme.outlineVariant}`
      }`}
    >
      {active && <Check size={16} />}
      {!active && icon}
      {label}
    </button>
  );
}

function ChatMessage({ sender, text, time, isSelf, theme }) {
  return (
    <div className={`flex flex-col ${isSelf ? 'items-end' : 'items-start'}`}>
      <span className={`text-[11px] font-medium ${theme.onSurfaceVariant} mb-1.5 ml-2`}>{sender}</span>
      <div className={`px-5 py-3.5 text-[15px] leading-relaxed ${isSelf ? `${theme.primaryContainer} ${theme.onPrimaryContainer} rounded-[24px] rounded-tr-[8px]` : `${theme.surfaceContainerHighest} rounded-[24px] rounded-tl-[8px]`}`}>
        {text}
      </div>
      <span className={`text-[11px] ${theme.onSurfaceVariant} mt-1.5 mr-2`}>{time}</span>
    </div>
  );
}

function RfItem({ ssid, type, channel, signal, str, theme }) {
  return (
    <div className={`${theme.surfaceContainerHigh} p-5 rounded-[32px] flex justify-between items-center ${squish}`}>
      <div>
        <div className="text-[17px] font-medium mb-1">{ssid}</div>
        <div className={`text-sm ${theme.onSurfaceVariant}`}>{type} • Ch {channel}</div>
      </div>
      <div className="flex flex-col items-end">
        <div className="text-[15px] font-bold text-[#81C995] mb-2">{signal}</div>
        <div className={`w-24 h-2 ${theme.surfaceContainerHighest} rounded-full overflow-hidden`}>
          <div className="h-full bg-[#81C995] rounded-full" style={{ width: `${str}%` }}></div>
        </div>
      </div>
    </div>
  );
}

// --- Audio Screen ---

function AudioScreen({ theme }) {
  const [gain, setGain] = useState(65);

  return (
    <div className="p-2 space-y-4 stagger-in">
      <div className={`${theme.surfaceContainerHigh} rounded-[32px] p-6 ${squish}`}>
        <div className="flex items-center gap-3 mb-6">
          <div className={`p-3 rounded-[16px] ${theme.surfaceContainerHighest}`}>
            <AudioLines size={22} className={theme.primary} />
          </div>
          <h2 className="text-xl font-medium">Spectrogram</h2>
        </div>
        
        <div className="h-32 w-full flex items-end justify-between space-x-[2px] overflow-hidden rounded-2xl">
          {[...Array(40)].map((_, i) => {
            const h1 = Math.random() * 80 + 20;
            const h2 = Math.random() * 60;
            const h3 = Math.random() * 30;
            return (
              <div key={i} className="w-full flex flex-col justify-end gap-[2px]">
                {h3 > 15 && <div className="w-full bg-[#FFB4AB] rounded-full" style={{ height: `${h3}%` }}></div>}
                {h2 > 10 && <div className="w-full bg-[#FFD073] rounded-full" style={{ height: `${h2}%` }}></div>}
                <div className="w-full bg-[#A8C7FA] rounded-full" style={{ height: `${h1}%` }}></div>
              </div>
            );
          })}
        </div>
        
        <div className={`mt-6 p-5 ${theme.surfaceContainerHighest} rounded-[24px]`}>
          <div className={`text-[11px] font-bold tracking-widest text-[#81C995] mb-2`}>LOCAL ML TRANSCRIPTION</div>
          <div className="text-[16px] italic leading-relaxed">"Checking the alignment on the north sector..."</div>
        </div>
      </div>

      {/* Expressive Thick Slider for Mic Gain */}
      <div className={`${theme.surfaceContainerHigh} rounded-[32px] p-6`}>
        <div className="flex justify-between items-center mb-4">
          <span className={`text-sm font-medium ${theme.onSurfaceVariant}`}>Mic Sensitivity</span>
          <span className="text-sm font-bold">{gain}%</span>
        </div>
        {/* Mocking the thick M3 slider */}
        <div className="w-full h-8 bg-[#36343B] rounded-full relative overflow-hidden group cursor-pointer" onClick={(e) => setGain(Math.floor((e.nativeEvent.offsetX / e.currentTarget.offsetWidth) * 100))}>
          <div className={`absolute top-0 left-0 h-full ${theme.primaryContainer} transition-all duration-300 ease-out`} style={{ width: `${gain}%` }}></div>
          {/* Vertical Pill Thumb */}
          <div className={`absolute top-1 bottom-1 w-2 bg-white rounded-full transition-all duration-300 ${squish}`} style={{ left: `calc(${gain}% - 4px)` }}></div>
        </div>
      </div>

      {/* Large Morphing FAB */}
      <div className={`${theme.surfaceContainerHigh} rounded-[40px] p-8 flex flex-col items-center justify-center mt-4`}>
        <div className="text-[48px] font-normal tracking-tighter mb-8">00:14:22</div>
        <button className={`w-28 h-28 rounded-[36px] bg-[#FFB4AB] text-[#690005] flex items-center justify-center shadow-lg ${morphFAB}`}>
          <div className="w-8 h-8 rounded-[8px] bg-[#690005]"></div>
        </button>
        <p className={`text-sm font-medium mt-6 ${theme.onSurfaceVariant}`}>Recording Uncompressed PCM</p>
      </div>
    </div>
  );
}

// --- Tools Screen (With Expressive Switches) ---

function ToolsScreen({ theme }) {
  const [switches, setSwitches] = useState({ ocr: true, logs: false });

  const toggle = (key) => setSwitches(s => ({ ...s, [key]: !s[key] }));

  return (
    <div className="p-2 space-y-3 stagger-in">
      
      {/* Material 3 Toggle List */}
      <div className={`${theme.surfaceContainerHigh} rounded-[32px] p-2 mb-4`}>
        <ToggleRow label="Enable Offline ML Models" active={switches.ocr} onClick={() => toggle('ocr')} theme={theme} />
        <div className={`h-[1px] mx-4 ${theme.outlineVariant} opacity-20`}></div>
        <ToggleRow label="Auto-save Sensor Logs" active={switches.logs} onClick={() => toggle('logs')} theme={theme} />
      </div>

      <ToolCard icon={<ScanText size={24} className="text-[#A8C7FA]" />} title="Optical Character Recognition" desc="Extract text locally." theme={theme} />
      <ToolCard icon={<Sun size={24} className="text-[#FFD073]" />} title="Morse Code Transceiver" desc="Transmit via LED flash." theme={theme} />
      <ToolCard icon={<Wifi size={24} className="text-[#81C995]" />} title="Local Network Diagnostics" desc="Ping test local routers." theme={theme} />
    </div>
  );
}

function ToggleRow({ label, active, onClick, theme }) {
  return (
    <div className={`flex justify-between items-center p-4 rounded-[24px] cursor-pointer hover:bg-white/5 ${spring}`} onClick={onClick}>
      <span className="text-[16px] font-medium">{label}</span>
      {/* Android 14+ Style Pill Switch */}
      <div className={`w-[52px] h-8 rounded-full p-1 flex items-center transition-colors duration-500 ease-[cubic-bezier(0.2,1.15,0.4,1)] ${active ? theme.primaryContainer : theme.surfaceContainerHighest}`}>
        <div className={`h-6 w-6 rounded-full flex items-center justify-center transform transition-transform duration-500 ease-[cubic-bezier(0.2,1.15,0.4,1)] ${active ? 'translate-x-[20px] bg-[#EADDFF]' : 'translate-x-0 bg-[#CAC4D0] scale-75'}`}>
           {active && <Check size={14} className="text-[#4F378B]" />}
        </div>
      </div>
    </div>
  );
}

function ToolCard({ icon, title, desc, theme }) {
  return (
    <button className={`w-full ${theme.surfaceContainerHigh} p-5 rounded-[32px] flex items-center gap-5 ${squish} text-left`}>
      <div className={`w-16 h-16 rounded-[20px] ${theme.surfaceContainerHighest} flex items-center justify-center flex-shrink-0`}>
        {icon}
      </div>
      <div>
        <h3 className="text-[17px] font-medium mb-1">{title}</h3>
        <p className={`text-sm ${theme.onSurfaceVariant}`}>{desc}</p>
      </div>
    </button>
  );
}

// --- Map Screen ---

function MapScreen({ theme }) {
  const [showDialog, setShowDialog] = useState(false);

  return (
    <div className="h-full relative bg-[#0F0D13] rounded-[32px] overflow-hidden m-2 stagger-in">
      <div className="absolute inset-0 opacity-10" 
           style={{ backgroundImage: 'linear-gradient(#E6E0E9 1px, transparent 1px), linear-gradient(90deg, #E6E0E9 1px, transparent 1px)', backgroundSize: '40px 40px' }}>
      </div>
      
      <div className="absolute inset-0 flex items-center justify-center">
        <div className="relative flex items-center justify-center">
          <div className="w-16 h-16 bg-[#D0BCFF]/30 rounded-full animate-ping absolute"></div>
          <div className="w-6 h-6 bg-[#D0BCFF] border-[4px] border-[#0F0D13] rounded-full relative z-10 shadow-lg"></div>
        </div>
      </div>

      <div className="absolute top-4 left-4 right-4 flex justify-between items-center">
        <span className={`${theme.surfaceContainerHigh} px-5 py-3 rounded-full text-sm font-bold shadow-xl text-[#81C995] flex items-center gap-2 ${squish}`}>
          <Navigation size={18} /> GNSS Locked
        </span>
      </div>

      {/* New subtle floating pill */}
      <div className="absolute bottom-6 left-4 right-4 flex justify-center z-20">
        <button 
          onClick={() => setShowDialog(true)}
          className={`${theme.surfaceContainerHighest} bg-opacity-95 backdrop-blur-sm px-6 py-3.5 rounded-full flex items-center gap-3 shadow-2xl ${squish} border border-white/5`}
        >
          <Database size={18} className={theme.primary} />
          <span className={`text-[13px] font-medium ${theme.onSurface}`}>Offline map data missing. Tap for setup.</span>
        </button>
      </div>

      {/* Setup Dialog Overlay */}
      {showDialog && (
        <div className="absolute inset-0 z-50 flex flex-col justify-end pointer-events-auto">
            <div className="absolute inset-0 bg-black/60 backdrop-blur-sm transition-opacity" onClick={() => setShowDialog(false)}></div>
            <div className={`relative ${theme.surfaceContainerHigh} m-4 p-6 rounded-[28px] animate-[slideUpFade_0.3s_ease-out]`}>
                <div className="flex justify-center mb-4"><MapIcon size={24} className={theme.primary} /></div>
                <h3 className="text-xl font-medium text-center mb-3">Offline Maps Setup</h3>
                <p className={`text-sm ${theme.onSurfaceVariant} text-center mb-5 leading-relaxed`}>
                    To use the map without a network connection, place your .mbtiles or .sqlite archives in this folder:
                </p>
                <div className="bg-black p-3 rounded-xl mb-6 border border-white/10">
                    <code className="text-[11px] text-[#A8C7FA] break-all leading-relaxed">
                        /storage/emulated/0/Android/data/com.example.offstack/files/osmdroid
                    </code>
                </div>
                <button onClick={() => setShowDialog(false)} className={`w-full py-3.5 rounded-full ${theme.primaryContainer} ${theme.onPrimaryContainer} font-medium ${squish}`}>
                    Got it
                </button>
            </div>
        </div>
      )}
    </div>
  );
}

// --- Bottom Navigation Item (Expressive M3) ---

function NavItem({ icon, label, isActive, onClick, theme }) {
  return (
    <button 
      onClick={onClick}
      className={`flex flex-col items-center justify-center w-[72px] space-y-1.5 group select-none`}
    >
      {/* Bouncy Active Indicator Pill */}
      <div className={`h-8 rounded-full flex items-center justify-center transition-all duration-500 ease-[cubic-bezier(0.2,1.2,0.3,1)] ${isActive ? `w-16 ${theme.secondaryContainer} ${theme.onSecondaryContainer}` : `w-8 text-[#CAC4D0] bg-transparent group-hover:bg-[#CAC4D0]/10`}`}>
        {/* Slight icon scale bounce on active */}
        <div className={`transition-transform duration-300 ${isActive ? 'scale-110' : 'scale-100'}`}>
           {icon}
        </div>
      </div>
      <span className={`text-[12px] font-medium transition-colors duration-300 ${isActive ? theme.onSurface : 'text-[#CAC4D0]'}`}>
        {label}
      </span>
    </button>
  );
}

// --- Expressive Bottom Sheet Overlay ---

function BottomSheet({ isOpen, onClose, theme }) {
  return (
    <div className={`absolute inset-0 z-50 pointer-events-none flex flex-col justify-end transition-opacity duration-300 ${isOpen ? 'opacity-100 pointer-events-auto' : 'opacity-0'}`}>
      {/* Scrim */}
      <div className="absolute inset-0 bg-black/60 backdrop-blur-sm transition-opacity" onClick={onClose}></div>
      
      {/* Sheet Content with Spring Animation */}
      <div className={`w-full h-2/3 ${theme.surfaceContainerLow} rounded-t-[40px] p-6 relative flex flex-col transform transition-transform duration-500 ease-[cubic-bezier(0.2,1.15,0.4,1)] ${isOpen ? 'translate-y-0' : 'translate-y-full'}`}>
        {/* Drag Handle */}
        <div className="w-full flex justify-center mb-6">
          <div className={`w-12 h-1.5 rounded-full ${theme.outlineVariant} opacity-50`}></div>
        </div>
        
        <h2 className="text-2xl font-normal mb-6">App Preferences</h2>
        
        <div className="space-y-4 flex-1 overflow-y-auto no-scrollbar">
          <div className={`p-5 rounded-[28px] ${theme.surfaceContainerHigh} ${squish}`}>
             <h3 className="text-[17px] font-medium mb-1">Theme Contrast</h3>
             <p className={`text-sm ${theme.onSurfaceVariant}`}>Adjust dynamic color intensity.</p>
          </div>
          <div className={`p-5 rounded-[28px] ${theme.surfaceContainerHigh} ${squish}`}>
             <h3 className="text-[17px] font-medium mb-1">Storage Management</h3>
             <p className={`text-sm ${theme.onSurfaceVariant}`}>1.2 GB used by offline map tiles.</p>
          </div>
          <div className={`p-5 rounded-[28px] ${theme.surfaceContainerHigh} ${squish}`}>
             <h3 className="text-[17px] font-medium mb-1">Developer Options</h3>
             <p className={`text-sm ${theme.onSurfaceVariant}`}>Access NDK debugging logs.</p>
          </div>
        </div>

        <button onClick={onClose} className={`w-full py-4 mt-4 rounded-full ${theme.primaryContainer} ${theme.onPrimaryContainer} font-medium text-[16px] ${squish}`}>
          Done
        </button>
      </div>
    </div>
  );
}