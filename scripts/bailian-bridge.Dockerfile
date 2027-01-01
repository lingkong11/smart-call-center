FROM python:3.11-alpine
WORKDIR /bridge
RUN pip install --no-cache-dir "websockets==13.1"
COPY scripts/bailian_bridge.py /bridge/bailian_bridge.py
EXPOSE 8765
CMD ["python", "/bridge/bailian_bridge.py"]
