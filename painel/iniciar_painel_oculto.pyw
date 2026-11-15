"""
Liga o painel do LumeStarTV igual ao "python painel.py", mas sem janela de terminal
(roda em segundo plano). Clique duas vezes neste arquivo para ligar.

Para ligar junto com o Windows: coloque um atalho deste arquivo na pasta de
Inicializar (tecla Windows + R, digite shell:startup, Enter, cole o atalho lá).

Para desligar: abra http://localhost:8080/admin, entre e clique em "Parar servidor".
Se não conseguir entrar, use o Gerenciador de Tarefas e finalize o processo "pythonw.exe".
"""
import os
import runpy

os.chdir(os.path.dirname(os.path.abspath(__file__)))
runpy.run_path("painel.py", run_name="__main__")
