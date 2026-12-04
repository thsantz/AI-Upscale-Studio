# AI Upscale Studio

Aplicativo Android modular de restauração e ampliação por IA para fotos e vídeos.

## Objetivo
Oferecer ferramentas de alta qualidade para upscale, restauração, redução de ruído e melhoria de imagem/vídeo, adaptando o processamento ao hardware disponível.

## Diretrizes do projeto
- Android nativo com Kotlin e Jetpack Compose.
- Motores independentes para fotos e vídeos.
- Execução de modelos por ONNX Runtime/NCNN, conforme compatibilidade e desempenho comprovados.
- Aceleração por GPU quando disponível, com fallback seguro para CPU.
- Processamento em blocos (tiles) e controle de memória para aparelhos variados.
- Modelos baixados sob demanda pelo AI Model Hub; não embutir grandes pesos no APK.
- Trabalhos em segundo plano, notificações, histórico e recuperação de tarefas.
- Diagnóstico técnico e progresso de processamento confiável.

## Módulos planejados
- Photo AI
- Video AI
- Face Lab
- Color Lab
- Video Restoration
- Advanced Studio
- AI Model Hub
- Histórico e diagnóstico

## Perfis
- **Ultra Quality** — prioriza qualidade, mesmo com maior tempo de processamento.
- **Smart Quality** — equilibra qualidade, memória e velocidade.
- **Manual Control** — permite ajustar modelo, escala, tiles e parâmetros disponíveis.

## Estado atual
Fase inicial: estruturação da arquitetura e validação de compatibilidade. Nenhum modelo é considerado definitivo até passar por testes de qualidade, desempenho, memória e compatibilidade em dispositivos reais.

## Compatibilidade
A versão mínima do Android e os backends de inferência serão definidos após a matriz de testes. Recursos avançados poderão variar conforme CPU, GPU, RAM, drivers e versão do Android.

## Licença
A definir.